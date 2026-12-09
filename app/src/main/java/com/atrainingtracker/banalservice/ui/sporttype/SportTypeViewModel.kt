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
import android.database.Cursor
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.util.safeEnumValueOf
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsPeriodHelper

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
    val isPlaceholder: Boolean = false
)

class SportTypeViewModel @JvmOverloads constructor(
    application: Application,
    private val workoutRepository: WorkoutRepository = WorkoutRepository.getInstance(application),
    private val sportTypesChangedFlow: Flow<Unit> = SportTypesRepository.sportTypesChanged
) : AndroidViewModel(application) {
    private val dbSportTypeManager = SportTypeDatabaseManager.getInstance(application)
    private val dbLinksHelper = SportTypeEquipmentLinkManager.getInstance(application)
    private val dbEquipmentHelper = EquipmentDbHelper.getInstance(application)


    private val _sportTypes = MutableStateFlow<List<SportTypeItem>>(emptyList())
    val sportTypes: StateFlow<List<SportTypeItem>> = _sportTypes.asStateFlow()

    @Volatile
    private var loadSportTypesJob: Job? = null
    private val loadGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    fun availableEquipment(bSportType: BSportType): List<EquipmentDbHelper.EquipmentData> {
        return dbEquipmentHelper.getEquipmentItems(bSportType, true)
    }

    init {
        loadSportTypes()
        observeWorkoutMutations()
        observeSportTypesChanged()
    }

    private fun observeWorkoutMutations() {
        viewModelScope.launch(Dispatchers.IO) {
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
        viewModelScope.launch(Dispatchers.IO) {
            sportTypesChangedFlow.collect {
                loadSportTypes()
            }
        }
    }

    @Synchronized
    fun loadSportTypes() {
        val myGeneration = loadGeneration.incrementAndGet()
        loadSportTypesJob?.cancel()
        loadSportTypesJob = viewModelScope.launch(Dispatchers.IO) {
            val list = mutableListOf<SportTypeItem>()
            val db = dbSportTypeManager.database
            val cursor = db.query(
                SportTypeDatabaseManager.SportType.TABLE,
                null, null, null, null, null,
                "${SportTypeDatabaseManager.SportType.MIN_AVG_SPEED} ASC"
            )

            cursor?.use {
                while (it.moveToNext()) {
                    if (!isActive) return@launch
                    list.add(readSportTypeItem(it))
                }
            }
            if (isActive && myGeneration == loadGeneration.get()) {
                _sportTypes.value = list
            }
        }
    }

    private fun readSportTypeItem(cursor: Cursor): SportTypeItem {
        val id = cursor.getLong(cursor.getColumnIndexOrThrow(SportTypeDatabaseManager.SportType.C_ID))
        val linkedEquipIds = dbLinksHelper.getEquipmentIdsForSport(id)
        val linkedEquipmentNames = linkedEquipIds.filter { it > 0 }.mapNotNull { equipId ->
            dbEquipmentHelper.getEquipmentNameFromId(equipId)
        }.joinToString(", ")

        val stats = workoutRepository.getSportTypeStats(id)
        val sportTypeName = cursor.getString(cursor.getColumnIndexOrThrow(SportTypeDatabaseManager.SportType.UI_NAME))
        val placeholderCol = cursor.getColumnIndex(SportTypeDatabaseManager.SportType.IS_PLACEHOLDER)
        val isPlaceholder = placeholderCol != -1 && cursor.getInt(placeholderCol) == 1
        val gcSubSportCol = cursor.getColumnIndex(SportTypeDatabaseManager.SportType.GOLDEN_CHEETAH_SUB_SPORT)
        val gcSubSport = if (gcSubSportCol != -1 && !cursor.isNull(gcSubSportCol)) {
            cursor.getString(gcSubSportCol)?.trim().orEmpty()
        } else {
            ""
        }

        return SportTypeItem(
            id = id,
            name = sportTypeName,
            bSportType = safeEnumValueOf(
                cursor.getString(cursor.getColumnIndexOrThrow(SportTypeDatabaseManager.SportType.BASE_SPORT_TYPE)),
                BSportType.UNKNOWN,
                "SportTypeViewModel"
            ),
            minSpeed = cursor.getDouble(cursor.getColumnIndexOrThrow(SportTypeDatabaseManager.SportType.MIN_AVG_SPEED)),
            maxSpeed = cursor.getDouble(cursor.getColumnIndexOrThrow(SportTypeDatabaseManager.SportType.MAX_AVG_SPEED)),
            stravaName = cursor.getString(cursor.getColumnIndexOrThrow(SportTypeDatabaseManager.SportType.STRAVA_NAME)),
            tcxName = cursor.getString(cursor.getColumnIndexOrThrow(SportTypeDatabaseManager.SportType.TCX_NAME)),
            gcName = cursor.getString(
                cursor.getColumnIndexOrThrow(SportTypeDatabaseManager.SportType.GOLDEN_CHEETAH_NAME)
            ),
            gcSubSport = gcSubSport,
            linkedEquipmentIds = linkedEquipIds,
            linkedEquipmentNames = linkedEquipmentNames,
            isEditable = SportTypeDatabaseManager.canDelete(id),
            firstUsed = stats.firstUsage?.substringBefore(" "),
            lastUsed = stats.lastUsage?.substringBefore(" "),
            statsData = StatsData.fromDatabase(
                primaryTitle = sportTypeName,
                secondaryTitle = getApplication<Application>().getString(R.string.stats_total),
                stats = stats,
                sportTypeId = id
            ),
            isPlaceholder = isPlaceholder
        )
    }

    fun getDetailedStats(sportTypeName: String, sportTypeId: Long, firstUsageDate: String?): List<StatsData> {
        return StatsPeriodHelper.getDetailedStats(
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
        // forward to the database manager, preserving osmRenderTheme while persisting gcSubSport (REQ-SET-143.1)
        viewModelScope.launch(Dispatchers.IO) {
            val actualId = dbSportTypeManager.updateSportTypeWithGcSubSport(
                item.id,
                item.name,
                item.bSportType,
                item.minSpeed,
                item.maxSpeed,
                item.stravaName,
                item.tcxName,
                item.gcName,
                item.gcSubSport
            )

            // also update the links
            if (actualId != -1L) {
                dbLinksHelper.updateLinksForSportType(actualId, item.linkedEquipmentIds)
            }

            // Refresh the list
            loadSportTypes()
        }
    }

    fun deleteSportType(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            dbSportTypeManager.delete(id)

            // also delete the links
            dbLinksHelper.updateLinksForSportType(id, emptyList())

            loadSportTypes()
        }
    }
}