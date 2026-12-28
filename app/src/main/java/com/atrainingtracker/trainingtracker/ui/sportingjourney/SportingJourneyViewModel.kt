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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.app.Application
import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.SportingJourneyRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "SportingJourneyVM"

/**
 * ViewModel orchestrating data loading and filter mutations for [SportingJourneyScreen] (REQ-SPT-002, REQ-SPT-003).
 */
class SportingJourneyViewModel @JvmOverloads constructor(
    application: Application,
    private val repository: SportingJourneyRepository = SportingJourneyRepository.getInstance(application),
    private val workoutRepository: WorkoutRepository? = null,
    private val isImperialFlow: Flow<Boolean>? = null
) : AndroidViewModel(application) {

    private val effectiveWorkoutRepo: WorkoutRepository? by lazy {
        workoutRepository ?: runCatching { WorkoutRepository.getInstance(application) }.getOrNull()
    }

    private val _uiState = MutableStateFlow(SportingJourneyData(isLoading = true))
    val uiState: StateFlow<SportingJourneyData> = _uiState.asStateFlow()

    private val _isImperial = MutableStateFlow(resolveIsImperialFromContext(application))
    val isImperial: StateFlow<Boolean> = _isImperial.asStateFlow()

    private var unitPrefs: SharedPreferences? = null
    private var unitPrefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var currentHorizon: SportingHorizon = SportingHorizon.AllTime
    private var currentSportFilter: SportingSportFilter = SportingSportFilter.ALL
    private var loadJob: Job? = null
    private var loadGeneration: Long = 0L

    init {
        loadData()
        observeWorkoutMutations()
        observeUnitPreference(application)
    }

    private fun observeWorkoutMutations() {
        val repo = effectiveWorkoutRepo ?: return
        viewModelScope.launch { repo.workoutMutationEvents.collect { loadData() } }
    }

    private fun observeUnitPreference(application: Application) {
        val injectedFlow = isImperialFlow
        if (injectedFlow != null) {
            viewModelScope.launch {
                var initialized = false
                injectedFlow.distinctUntilChanged().collect { imperial ->
                    val changed = initialized && _isImperial.value != imperial
                    _isImperial.value = imperial
                    initialized = true
                    if (changed) loadData()
                }
            }
            return
        }
        val prefs = safeDefaultSharedPreferences(application) ?: return
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == TrainingApplication.SP_UNITS || key == null) {
                val updated = resolveIsImperialFromPrefs(shared)
                viewModelScope.launch {
                    if (_isImperial.value != updated) {
                        _isImperial.value = updated
                        loadData()
                    }
                }
            }
        }
        unitPrefs = prefs
        unitPrefListener = listener
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    override fun onCleared() {
        unitPrefListener?.let { unitPrefs?.unregisterOnSharedPreferenceChangeListener(it) }
        unitPrefListener = null
        unitPrefs = null
        super.onCleared()
    }

    /**
     * Loads retrospective data for snapshotted filters and clears `isLoading` for active generation
     * (`REQ-SPT-010.3`).
     */
    @Suppress("TooGenericExceptionCaught")
    fun loadData() {
        loadJob?.cancel()
        val targetHorizon = currentHorizon
        val targetSport = currentSportFilter
        val generation = ++loadGeneration
        _uiState.value = _uiState.value.copy(horizon = targetHorizon, sportFilter = targetSport, isLoading = true)
        loadJob = viewModelScope.launch {
            var loadedData: SportingJourneyData? = null
            try {
                loadedData = repository.loadJourneyData(targetHorizon, targetSport)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load sporting journey for $targetHorizon / $targetSport", e)
            } finally {
                if (generation == loadGeneration && isActive) {
                    _uiState.value = loadedData?.copy(isLoading = false)
                        ?: _uiState.value.copy(horizon = targetHorizon, sportFilter = targetSport, isLoading = false)
                }
            }
        }
    }

    /** Updates the time horizon (All-Time vs calendar year) and refreshes data. */
    fun setHorizon(horizon: SportingHorizon) {
        if (currentHorizon == horizon) return
        currentHorizon = horizon
        loadData()
    }

    /** Updates the sport filter and refreshes data. */
    fun setSportFilter(filter: SportingSportFilter) {
        if (currentSportFilter == filter) return
        currentSportFilter = filter
        loadData()
    }
}
