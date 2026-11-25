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
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel powering the dedicated Races & Epics showcase destination (`REQ-REV-019`, `ATT-9023`).
 *
 * Observes [WorkoutRepository.allWorkouts] reactively without direct SQLite access (`REQ-PRO-050.1`)
 * and exposes a public 1-argument `(Application)` constructor for Android framework ViewModel
 * reflection (`REQ-ARC-004`). Also retains [racesSubView] state so future Race History Evaluation
 * (`ATT-9027`) integrates directly into the Races tab without refactoring navigation.
 */
class RacesAndEpicsViewModel(application: Application) : AndroidViewModel(application) {
    private val workoutRepo = WorkoutRepository.getInstance(application)

    private val _selectedTab = MutableStateFlow(MilestoneTab.RACES)
    val selectedTab: StateFlow<MilestoneTab> = _selectedTab.asStateFlow()

    private val _racesSubView = MutableStateFlow(RacesSubView.LIST)
    val racesSubView: StateFlow<RacesSubView> = _racesSubView.asStateFlow()

    val uiState: StateFlow<RacesAndEpicsUiState> = workoutRepo.allWorkouts
        .map { allWorkouts ->
            val races = filterRaceWorkouts(allWorkouts)
            val epics = filterEpicWorkouts(allWorkouts)
            RacesAndEpicsUiState(
                raceWorkouts = races,
                epicWorkouts = epics,
                raceStats = calculateMilestoneAggregateStats(races),
                epicStats = calculateMilestoneAggregateStats(epics),
                isLoading = false
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = RacesAndEpicsUiState()
        )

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
    }
}
