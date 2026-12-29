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

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.app.Application
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData

/**
 * Pure proposal-building helper for [EditWorkoutViewModel] sport-type dropdown suggestions
 * (`REQ-SET-064.11`, `REQ-SET-064.15`, `REQ-SET-064.16`).
 */
internal object EditWorkoutSportProposalHelper {

    @Suppress("LongParameterList")
    fun buildSuggestedSportTypeNames(
        application: Application,
        data: WorkoutData,
        allSportTypesLabel: String,
        manualSport: Boolean,
        discoveryManager: EquipmentAndSportTypeDiscoveryManager,
        sportTypesRepository: SportTypesRepository,
        sportTypesById: Map<Long, SimpleSportTypeInfo>,
        clusterSuggestions: List<Pair<WorkoutCluster, Double>>,
        explicitClusterProbableSportId: Long? = null
    ): List<String> {
        val linkedSportIds = discoveryManager.getLinkedSportTypeIds(data.id)
        val resolvedIdNames = linkedSportIds.mapNotNull { id ->
            resolveSportName(id, sportTypesById, sportTypesRepository)
        }
        val linkedSportNames = if (resolvedIdNames.size >= linkedSportIds.size && resolvedIdNames.isNotEmpty()) {
            resolvedIdNames.distinct()
        } else {
            (resolvedIdNames + discoveryManager.getLinkedSportTypeNames(data.id))
                .filter { it.isNotBlank() }
                .distinct()
        }
        val suggestedSports = combineCandidateSports(
            application = application,
            data = data,
            linkedSportIds = linkedSportIds,
            linkedSportNames = linkedSportNames,
            manualSport = manualSport,
            discoveryManager = discoveryManager,
            sportTypesRepository = sportTypesRepository,
            sportTypesById = sportTypesById,
            clusterSuggestions = clusterSuggestions,
            explicitClusterProbableSportId = explicitClusterProbableSportId
        )
        if (data.sportName.isNotBlank() && !suggestedSports.contains(data.sportName)) {
            suggestedSports.add(0, data.sportName)
        }
        suggestedSports.add(allSportTypesLabel)
        return suggestedSports
    }

    @Suppress("LongParameterList")
    private fun combineCandidateSports(
        application: Application,
        data: WorkoutData,
        linkedSportIds: Set<Long>,
        linkedSportNames: List<String>,
        manualSport: Boolean,
        discoveryManager: EquipmentAndSportTypeDiscoveryManager,
        sportTypesRepository: SportTypesRepository,
        sportTypesById: Map<Long, SimpleSportTypeInfo>,
        clusterSuggestions: List<Pair<WorkoutCluster, Double>>,
        explicitClusterProbableSportId: Long?
    ): MutableList<String> {
        if (linkedSportNames.size >= 2) {
            return linkedSportNames.toMutableList()
        }
        val clusterSportName = resolveAssignedClusterSportName(
            application = application,
            clusterId = data.clusterId,
            explicitClusterProbableSportId = explicitClusterProbableSportId,
            clusterSuggestions = clusterSuggestions,
            sportTypesById = sportTypesById,
            sportTypesRepository = sportTypesRepository
        )
        val hasNoLinkedSports = linkedSportIds.isEmpty() && linkedSportNames.isEmpty()
        val isSpeedCompatible = data.avgSpeedMps > 0.0 &&
            discoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, data.avgSpeedMps)
                .contains(data.bSportType)
        val canUseMultiSport = data.bSportType == BSportType.UNKNOWN || (hasNoLinkedSports && isSpeedCompatible)
        val targetSport = if (!manualSport && canUseMultiSport) BSportType.UNKNOWN else data.bSportType
        val speedBasedSports = discoveryManager.getSpeedBasedSportTypeNames(targetSport, data.avgSpeedMps)
        val combined = LinkedHashSet<String>()
        if (linkedSportNames.size == 1) {
            combined.addAll(linkedSportNames)
            clusterSportName?.let { combined.add(it) }
            combined.addAll(speedBasedSports)
        } else {
            combined.addAll(speedBasedSports)
            clusterSportName?.let { combined.add(it) }
        }
        return combined.toMutableList()
    }

    private fun resolveAssignedClusterSportName(
        application: Application,
        clusterId: Long,
        explicitClusterProbableSportId: Long?,
        clusterSuggestions: List<Pair<WorkoutCluster, Double>>,
        sportTypesById: Map<Long, SimpleSportTypeInfo>,
        sportTypesRepository: SportTypesRepository
    ): String? {
        val probableSportId = explicitClusterProbableSportId?.takeIf { it > 0L }
            ?: clusterId.takeIf { it > 0L }?.let { id ->
                clusterSuggestions.find { it.first.id == id }?.first?.probableSportId
                    ?: WorkoutClusterEngine.getInstance(application).getClusterById(id)?.probableSportId
            }
            ?: -1L
        if (probableSportId <= 0L) return null
        return resolveSportName(probableSportId, sportTypesById, sportTypesRepository)
    }

    private fun resolveSportName(
        sportId: Long,
        sportTypesById: Map<Long, SimpleSportTypeInfo>,
        sportTypesRepository: SportTypesRepository
    ): String? {
        return sportTypesById[sportId]?.name?.takeIf { it.isNotBlank() }
            ?: sportTypesRepository.getUIName(sportId).takeIf { it.isNotBlank() }
    }
}
