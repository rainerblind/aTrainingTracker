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
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel powering the dedicated Races & Epics showcase destination and Race History Evaluation
 * (`REQ-REV-019`, `REQ-REV-020`, `ATT-9023`, `ATT-9027`).
 *
 * Observes [WorkoutRepository.allWorkouts] and loads official [RaceResult] records via
 * [WorkoutRepository.getAllRaceResults] on [Dispatchers.IO] without direct SQLite access
 * (`REQ-PRO-050.1`). Exposes a public 1-argument `(Application)` constructor for Android framework
 * ViewModel reflection (`REQ-ARC-004`).
 */
class RacesAndEpicsViewModel(application: Application) : AndroidViewModel(application) {
    private val workoutRepo = WorkoutRepository.getInstance(application)

    private val _selectedTab = MutableStateFlow(MilestoneTab.RACES)
    val selectedTab: StateFlow<MilestoneTab> = _selectedTab.asStateFlow()

    private val _racesSubView = MutableStateFlow(RacesSubView.LIST)
    val racesSubView: StateFlow<RacesSubView> = _racesSubView.asStateFlow()

    private val _raceResults = MutableStateFlow<List<RaceResult>>(emptyList())

    val uiState: StateFlow<RacesAndEpicsUiState> = combine(
        workoutRepo.allWorkouts,
        _raceResults
    ) { allWorkouts, raceResults ->
        val races = filterRaceWorkouts(allWorkouts)
        val epics = filterEpicWorkouts(allWorkouts)
        val activeRaceIds = races.mapTo(HashSet()) { it.id }
        val activeRaceResults = if (allWorkouts.isEmpty()) {
            raceResults.filter { it.workoutId == null }
        } else {
            raceResults.filter { result ->
                val wid = result.workoutId
                wid == null || wid in activeRaceIds
            }
        }
        RacesAndEpicsUiState(
            raceWorkouts = races,
            epicWorkouts = epics,
            raceResults = activeRaceResults,
            raceStats = calculateMilestoneAggregateStats(races),
            epicStats = calculateMilestoneAggregateStats(epics),
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RacesAndEpicsUiState()
    )

    init {
        viewModelScope.launch {
            workoutRepo.allWorkouts.collect {
                refreshRaceResults()
            }
        }
    }

    fun selectTab(tab: MilestoneTab) {
        _selectedTab.value = tab
    }

    fun selectRacesSubView(subView: RacesSubView) {
        _racesSubView.value = subView
    }

    fun loadWorkoutsIfNeeded() {
        if (workoutRepo.allWorkouts.value.isEmpty()) {
            viewModelScope.launch {
                workoutRepo.loadAllWorkouts()
            }
        }
        refreshRaceResults()
    }

    /**
     * Reloads all persisted [RaceResult] rows off the main thread (`REQ-REV-020.1`).
     */
    fun refreshRaceResults() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                workoutRepo.getAllRaceResults()
            }
            _raceResults.value = loaded
        }
    }
}
