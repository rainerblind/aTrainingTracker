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

package com.atrainingtracker.banalservice.ui.sporttype

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.SportTypeEquipmentOption
import com.atrainingtracker.trainingtracker.repositories.SportTypeSaveRequest
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsPeriodHelper
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapPreferences
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapThemeResolver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

data class SportTypeItem(
    val id: Long,
    val name: String,
    val bSportType: BSportType,
    val minSpeed: Double,
    val maxSpeed: Double,
    val stravaName: String?,
    val tcxName: String,
    val gcName: String,
    val gcSubSport: String = "",
    val linkedEquipmentIds: List<Long>,
    val linkedEquipmentNames: String,
    val isEditable: Boolean,
    val firstUsed: String?,
    val lastUsed: String?,
    val statsData: StatsData,
    val isPlaceholder: Boolean = false,
    val osmRenderTheme: String? = null
)

class SportTypeViewModel @JvmOverloads constructor(
    application: Application,
    private val workoutRepository: WorkoutRepository = WorkoutRepository.getInstance(application),
    private val sportTypesChangedFlow: Flow<Unit> = SportTypesRepository.sportTypesChanged,
    private val sportTypesRepository: SportTypesRepository = SportTypesRepository.getInstance(application),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    private val _sportTypes = MutableStateFlow<List<SportTypeItem>>(emptyList())
    val sportTypes: StateFlow<List<SportTypeItem>> = _sportTypes.asStateFlow()

    /** Reactive Tier-3 Global fallback Offline OSM render theme (`REQ-MAP-084.1`). */
    val globalOsmRenderTheme: StateFlow<OfflineMapRenderTheme> =
        OfflineMapPreferences.observeRenderTheme(application)

    /** Reactive Tier-2 per-[BSportType] Offline OSM render theme overrides (`REQ-MAP-084.1`). */
    val bSportOsmRenderThemes: StateFlow<Map<BSportType, OfflineMapRenderTheme?>> =
        OfflineMapPreferences.observeBSportRenderThemes(application)

    /** Resolves the effective inherited Offline OSM render theme for [bSportType] (`REQ-MAP-084.1`). */
    fun resolveInheritedOsmRenderTheme(bSportType: BSportType): OfflineMapRenderTheme =
        OfflineMapThemeResolver.resolveRenderTheme(
            sportTypeOverride = null,
            bSportType = bSportType,
            bSportOverrides = bSportOsmRenderThemes.value,
            globalFallback = globalOsmRenderTheme.value
        )

    @Volatile
    private var loadSportTypesJob: Job? = null
    private val loadGeneration = AtomicLong(0L)

    /** Resolves active linkable equipment off the Main Thread (`REQ-SET-147.1`, `REQ-SET-147.5`). */
    suspend fun availableEquipment(bSportType: BSportType): List<SportTypeEquipmentOption> =
        withContext(ioDispatcher) {
            sportTypesRepository.getAvailableEquipment(bSportType)
        }

    init {
        loadSportTypes()
        observeWorkoutMutations()
        observeSportTypesChanged()
    }

    private fun observeWorkoutMutations() {
        viewModelScope.launch(ioDispatcher) {
            workoutRepository.workoutMutationEvents.collect {
                loadSportTypes()
            }
        }
    }

    /**
     * Observes external SportType.db mutations (e.g. Swimming activation in Expert Settings)
     * so SportTypesTabsScreen updates immediately without an app restart (REQ-SET-134.2).
     */
    private fun observeSportTypesChanged() {
        viewModelScope.launch(ioDispatcher) {
            sportTypesChangedFlow.collect {
                loadSportTypes()
            }
        }
    }

    @Synchronized
    fun loadSportTypes() {
        val myGeneration = loadGeneration.incrementAndGet()
        loadSportTypesJob?.cancel()
        loadSportTypesJob = viewModelScope.launch(ioDispatcher) {
            val rows = sportTypesRepository.getAllSportTypeRows()
            val list = ArrayList<SportTypeItem>(rows.size)
            val totalLabel = getApplication<Application>().getString(R.string.stats_total)
            for (row in rows) {
                if (!isActive) return@launch
                val linkedEquipIds = sportTypesRepository.getLinkedEquipmentIds(row.id)
                val linkedEquipmentNames = sportTypesRepository.getEquipmentNamesByIds(linkedEquipIds)
                    .joinToString(", ")
                val stats = workoutRepository.getSportTypeStats(row.id)
                list.add(
                    SportTypeItem(
                        id = row.id,
                        name = row.uiName,
                        bSportType = row.bSportType,
                        minSpeed = row.minAvgSpeed,
                        maxSpeed = row.maxAvgSpeed,
                        stravaName = row.stravaName,
                        tcxName = row.tcxName,
                        gcName = row.gcName,
                        gcSubSport = row.gcSubSport,
                        linkedEquipmentIds = linkedEquipIds,
                        linkedEquipmentNames = linkedEquipmentNames,
                        isEditable = sportTypesRepository.canDelete(row.id),
                        firstUsed = stats.firstUsage?.substringBefore(" "),
                        lastUsed = stats.lastUsage?.substringBefore(" "),
                        statsData = StatsData.fromDatabase(
                            primaryTitle = row.uiName,
                            secondaryTitle = totalLabel,
                            stats = stats,
                            sportTypeId = row.id
                        ),
                        isPlaceholder = row.isPlaceholder,
                        osmRenderTheme = row.osmRenderTheme
                    )
                )
            }
            if (isActive && myGeneration == loadGeneration.get()) {
                _sportTypes.value = list
            }
        }
    }

    /** Loads period-breakdown statistics off the Main Thread (`REQ-SET-147.1`). */
    suspend fun getDetailedStats(sportTypeName: String, sportTypeId: Long, firstUsageDate: String?): List<StatsData> =
        withContext(ioDispatcher) {
            StatsPeriodHelper.getDetailedStats(
                context = getApplication(),
                firstUsageDate = firstUsageDate,
                fetchPeriod = { title, startS, endS ->
                    val raw = workoutRepository.getSportTypeStatsForPeriod(sportTypeId, startS, endS)
                    StatsData.fromDatabase(
                        primaryTitle = sportTypeName,
                        secondaryTitle = title,
                        stats = raw,
                        sportTypeId = sportTypeId,
                        startTimeS = startS,
                        endTimeS = endS
                    )
                }
            )
        }

    fun saveSportType(item: SportTypeItem) {
        viewModelScope.launch(ioDispatcher) {
            sportTypesRepository.saveSportType(
                SportTypeSaveRequest(
                    id = item.id,
                    name = item.name,
                    bSportType = item.bSportType,
                    minSpeed = item.minSpeed,
                    maxSpeed = item.maxSpeed,
                    stravaName = item.stravaName,
                    tcxName = item.tcxName,
                    gcName = item.gcName,
                    gcSubSport = item.gcSubSport,
                    linkedEquipmentIds = item.linkedEquipmentIds,
                    osmRenderTheme = item.osmRenderTheme,
                    updateOsmRenderTheme = true
                )
            )
            OfflineMapThemeResolver.invalidateSportCache()
            loadSportTypes()
        }
    }

    /** Deletes custom sport type and its links strictly when `canDelete(id)` is true (`REQ-SET-147.1`). */
    fun deleteSportType(id: Long) {
        viewModelScope.launch(ioDispatcher) {
            if (sportTypesRepository.deleteSportTypeIfAllowed(id)) {
                loadSportTypes()
            }
        }
    }
}
