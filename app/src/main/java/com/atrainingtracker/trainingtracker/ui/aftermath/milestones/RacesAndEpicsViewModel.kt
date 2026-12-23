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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel powering the dedicated Races & Epics showcase destination, Race History Evaluation,
 * and manual historical race entry with same-day workout overlap linking
 * (`REQ-REV-019`, `REQ-REV-020`, `REQ-REV-026`, `ATT-9023`, `ATT-9027`, `ATT-9843`, `ATT-9866`).
 *
 * Observes [WorkoutRepository.allWorkouts], loads official [RaceResult] records via
 * [WorkoutRepository.getAllRaceResults], and batch-loads attached workout photos via
 * [WorkoutRepository.getWorkoutPhotosForWorkouts] strictly on [Dispatchers.IO] without direct
 * SQLite access (`REQ-PRO-050.1`). Exposes a public 1-argument `(Application)` constructor for
 * Android framework ViewModel reflection (`REQ-ARC-004`).
 */
class RacesAndEpicsViewModel @JvmOverloads constructor(
    application: Application,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {
    private val workoutRepo = WorkoutRepository.getInstance(application)

    private val _selectedTab = MutableStateFlow(MilestoneTab.RACES)
    val selectedTab: StateFlow<MilestoneTab> = _selectedTab.asStateFlow()

    private val _racesSubView = MutableStateFlow(RacesSubView.LIST)
    val racesSubView: StateFlow<RacesSubView> = _racesSubView.asStateFlow()

    private val _selectedListSport = MutableStateFlow<RaceSportType?>(null)
    val selectedListSport: StateFlow<RaceSportType?> = _selectedListSport.asStateFlow()

    private val _raceResults = MutableStateFlow<List<RaceResult>>(emptyList())
    private val _workoutPhotos = MutableStateFlow<Map<Long, List<WorkoutPhotoEntry>>>(emptyMap())

    private val _manualRaceForm = MutableStateFlow<ManualRaceFormState?>(null)
    val manualRaceForm: StateFlow<ManualRaceFormState?> = _manualRaceForm.asStateFlow()

    private val _pendingSameDayLink = MutableStateFlow<PendingSameDayRaceLink?>(null)
    val pendingSameDayLink: StateFlow<PendingSameDayRaceLink?> = _pendingSameDayLink.asStateFlow()

    private val _pendingDeleteStandaloneRace = MutableStateFlow<RaceResult?>(null)
    val pendingDeleteStandaloneRace: StateFlow<RaceResult?> = _pendingDeleteStandaloneRace.asStateFlow()

    private val _isSavingManualRace = MutableStateFlow(false)
    val isSavingManualRace: StateFlow<Boolean> = _isSavingManualRace.asStateFlow()

    private var manualRaceMutationJob: Job? = null
    private var photoLoadJob: Job? = null
    private var lastLoadedPhotoWorkoutIds: Set<Long> = emptySet()

    val uiState: StateFlow<RacesAndEpicsUiState> = combine(
        workoutRepo.allWorkouts,
        _raceResults,
        _workoutPhotos
    ) { allWorkouts, raceResults, workoutPhotos ->
        val races = filterRaceWorkouts(allWorkouts)
        val epics = filterEpicWorkouts(allWorkouts)
        val activeRaceIds = races.mapTo(HashSet()) { it.id }
        val activeMilestoneIds = HashSet<Long>(races.size + epics.size).apply {
            races.forEach { add(it.id) }
            epics.forEach { add(it.id) }
        }
        val activeRaceResults = if (allWorkouts.isEmpty()) {
            raceResults.filter { it.workoutId == null }
        } else {
            raceResults.filter { result ->
                val wid = result.workoutId
                wid == null || wid in activeRaceIds
            }
        }
        val scopedPhotos = if (activeMilestoneIds.isEmpty()) {
            emptyMap()
        } else {
            workoutPhotos.filterKeys { it in activeMilestoneIds }
        }
        RacesAndEpicsUiState(
            raceWorkouts = races,
            epicWorkouts = epics,
            raceResults = activeRaceResults,
            raceStats = calculateRaceMilestoneAggregateStats(races, activeRaceResults),
            raceOfficialStats = calculateRaceHallOfFameOfficialStats(races, activeRaceResults),
            epicStats = calculateMilestoneAggregateStats(epics),
            workoutPhotos = scopedPhotos,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RacesAndEpicsUiState()
    )

    init {
        viewModelScope.launch {
            workoutRepo.allWorkouts.collect { allWorkouts ->
                refreshRaceResults()
                val milestoneIds = buildMilestoneWorkoutIds(allWorkouts)
                refreshMilestonePhotosForIds(milestoneIds, force = false)
            }
        }
        viewModelScope.launch {
            workoutRepo.raceResultsVersion.drop(1).collect {
                refreshRaceResults()
            }
        }
    }

    fun currentUnits(): MyUnits =
        runCatching { TrainingApplication.getUnit() }.getOrNull() ?: MyUnits.METRIC

    fun selectTab(tab: MilestoneTab) {
        _selectedTab.value = tab
    }

    fun selectRacesSubView(subView: RacesSubView) {
        _racesSubView.value = subView
    }

    /**
     * Selects the active sport filter chip in **Races -> List** (`null` = All sports)
     * (`REQ-REV-026.3.1`, `ATT-10737`).
     */
    fun selectListSport(sport: RaceSportType?) {
        _selectedListSport.value = sport
    }

    fun openAddManualRace() {
        _pendingSameDayLink.value = null
        _manualRaceForm.value = ManualRaceFormState()
    }

    fun openEditStandaloneRace(result: RaceResult) {
        if (result.workoutId != null || result.id <= 0L) return
        _pendingSameDayLink.value = null
        _manualRaceForm.value = ManualRaceFormState.fromRaceResult(result, currentUnits())
    }

    fun updateManualRaceForm(updated: ManualRaceFormState) {
        _manualRaceForm.value = updated
    }

    fun dismissManualRaceForm() {
        _manualRaceForm.value = null
    }

    /**
     * Saves an edited standalone race directly, or checks for same-day workout overlaps on
     * [Dispatchers.IO] when creating a new manual race (`REQ-REV-026.1`, `REQ-REV-026.2`).
     */
    fun submitManualRaceForm(form: ManualRaceFormState) {
        if (manualRaceMutationJob?.isActive == true) return
        val units = currentUnits()
        if (form.validate(units).hasErrors) return

        launchManualRaceMutation {
            if (form.isEditing) {
                val standalone = form.toStandaloneRaceResult(units) ?: return@launchManualRaceMutation
                val savedId = runIoCatching { workoutRepo.upsertRaceResult(standalone) }
                    ?: return@launchManualRaceMutation
                if (savedId > 0L) {
                    _isSavingManualRace.value = false
                    _manualRaceForm.value = null
                    refreshRaceResults()
                }
                return@launchManualRaceMutation
            }

            val candidates = runIoCatching {
                workoutRepo.findSameDayRaceCandidates(form.raceDate, form.sportType.toPreferredBSportType())
            } ?: emptyList()

            if (candidates.isNotEmpty()) {
                _isSavingManualRace.value = false
                _manualRaceForm.value = null
                _pendingSameDayLink.value = PendingSameDayRaceLink(
                    draft = form,
                    candidates = candidates
                )
            } else {
                val standalone = form.toStandaloneRaceResult(units) ?: return@launchManualRaceMutation
                val savedId = runIoCatching { workoutRepo.upsertRaceResult(standalone) }
                    ?: return@launchManualRaceMutation
                if (savedId > 0L) {
                    _isSavingManualRace.value = false
                    _manualRaceForm.value = null
                    refreshRaceResults()
                }
            }
        }
    }

    /**
     * Links the pending manual race to [workout], setting `race = true`, updating blank/default
     * workout names, and avoiding any duplicate standalone entry (`REQ-REV-026.2`).
     */
    fun linkPendingRaceToWorkout(workout: WorkoutData) {
        val pending = _pendingSameDayLink.value.takeUnless { manualRaceMutationJob?.isActive == true } ?: return
        val units = currentUnits()
        val updatedWorkout = applyLinkedRaceMetadataToWorkout(
            workout = workout,
            eventName = pending.draft.eventNameText,
            notes = pending.draft.notesText
        )
        val linkedResult = pending.draft.toLinkedRaceResult(updatedWorkout, units) ?: return

        launchManualRaceMutation {
            val savedId = runIoCatching {
                workoutRepo.linkRaceResultToWorkout(updatedWorkout, linkedResult)
            } ?: return@launchManualRaceMutation
            if (savedId > 0L) {
                _isSavingManualRace.value = false
                _pendingSameDayLink.value = null
                refreshRaceResults()
            }
        }
    }

    /**
     * Saves the pending manual race separately as a standalone entry (`workoutId = null`) even
     * though one or more workouts exist on the same date (`REQ-REV-026.2`).
     */
    fun savePendingRaceStandalone() {
        val pending = _pendingSameDayLink.value.takeUnless { manualRaceMutationJob?.isActive == true } ?: return
        val units = currentUnits()
        val standalone = pending.draft.toStandaloneRaceResult(units) ?: return

        launchManualRaceMutation {
            val savedId = runIoCatching { workoutRepo.upsertRaceResult(standalone) }
                ?: return@launchManualRaceMutation
            if (savedId > 0L) {
                _isSavingManualRace.value = false
                _pendingSameDayLink.value = null
                refreshRaceResults()
            }
        }
    }

    /**
     * Cancels the overlap sheet and restores the user's draft in [ManualRaceEntrySheet].
     */
    fun dismissPendingSameDayLink() {
        val draft = _pendingSameDayLink.value?.draft
        _pendingSameDayLink.value = null
        if (draft != null) {
            _manualRaceForm.value = draft
        }
    }

    fun requestDeleteStandaloneRace(result: RaceResult) {
        if (result.workoutId != null || result.id <= 0L) return
        _pendingDeleteStandaloneRace.value = result
    }

    fun dismissDeleteStandaloneRace() {
        _pendingDeleteStandaloneRace.value = null
    }

    fun confirmDeleteStandaloneRace() {
        if (manualRaceMutationJob?.isActive == true) return
        val target = _pendingDeleteStandaloneRace.value ?: return
        _pendingDeleteStandaloneRace.value = null
        if (_manualRaceForm.value?.editingRaceResultId == target.id) {
            _manualRaceForm.value = null
        }
        launchManualRaceMutation {
            val deleted = runIoCatching { workoutRepo.deleteRaceResultById(target.id) } ?: false
            if (deleted) {
                _isSavingManualRace.value = false
                refreshRaceResults()
            }
        }
    }

    private fun launchManualRaceMutation(block: suspend () -> Unit) {
        if (manualRaceMutationJob?.isActive == true) return
        manualRaceMutationJob = viewModelScope.launch {
            _isSavingManualRace.value = true
            try {
                block()
            } finally {
                _isSavingManualRace.value = false
            }
        }
    }

    private suspend fun <T> runIoCatching(block: suspend () -> T): T? = try {
        withContext(ioDispatcher) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun loadWorkoutsIfNeeded() {
        if (workoutRepo.allWorkouts.value.isEmpty()) {
            viewModelScope.launch {
                workoutRepo.loadAllWorkouts()
            }
        }
        refreshRaceResults()
        refreshMilestonePhotos(force = true)
    }

    /**
     * Reloads all persisted [RaceResult] rows off the main thread (`REQ-REV-020.1`).
     */
    fun refreshRaceResults() {
        viewModelScope.launch {
            val loaded = try {
                withContext(ioDispatcher) {
                    workoutRepo.getAllRaceResults()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            _raceResults.value = loaded
        }
    }

    /**
     * Batch-reloads attached workout photos for currently displayed Race & Epic workouts strictly
     * on [Dispatchers.IO] (`REQ-REV-019.6`, `ATT-9843`).
     */
    fun refreshMilestonePhotos(force: Boolean = true) {
        val milestoneIds = buildMilestoneWorkoutIds(workoutRepo.allWorkouts.value)
        refreshMilestonePhotosForIds(milestoneIds, force = force)
    }

    private fun buildMilestoneWorkoutIds(allWorkouts: List<WorkoutData>): Set<Long> =
        allWorkouts
            .asSequence()
            .filter { it.race || it.epic }
            .map { it.id }
            .filter { it > 0L }
            .toSet()

    private fun refreshMilestonePhotosForIds(milestoneIds: Set<Long>, force: Boolean) {
        if (milestoneIds.isEmpty()) {
            photoLoadJob?.cancel()
            lastLoadedPhotoWorkoutIds = emptySet()
            _workoutPhotos.value = emptyMap()
            return
        }
        if (!force && milestoneIds == lastLoadedPhotoWorkoutIds) {
            return
        }
        photoLoadJob?.cancel()
        photoLoadJob = viewModelScope.launch {
            val loaded = try {
                withContext(ioDispatcher) {
                    workoutRepo.getWorkoutPhotosForWorkouts(milestoneIds)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            lastLoadedPhotoWorkoutIds = milestoneIds
            _workoutPhotos.value = loaded
        }
    }
}
