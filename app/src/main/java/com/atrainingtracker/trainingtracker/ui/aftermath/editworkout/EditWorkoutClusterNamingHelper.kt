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
 */

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.content.Context
import com.atrainingtracker.trainingtracker.database.WorkoutAutoNamingHelper
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.toLegacyMyLocation
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Pure naming and state-transition helpers for *Lieblingsstrecke* actions in [EditWorkoutViewModel]
 * (`REQ-SET-059.6`–`.9`, `REQ-SET-072.3`–`.6`).
 */
internal object EditWorkoutClusterNamingHelper {

    fun shouldRecomputeNameOnUnassign(workout: WorkoutData): Boolean {
        val trimmedName = workout.workoutName.trim()
        val trimmedFileBase = workout.fileBaseName?.trim().orEmpty()
        if (trimmedName.isEmpty() || trimmedName == trimmedFileBase) return true
        val trimmedCluster = workout.clusterName?.trim()
        return !trimmedCluster.isNullOrEmpty() &&
            WorkoutClusterEngine.stripHitCount(trimmedName) ==
            WorkoutClusterEngine.stripHitCount(trimmedCluster)
    }

    fun resolveUnassignedFallbackName(workout: WorkoutData): String =
        workout.fileBaseName?.takeIf { it.isNotBlank() }
            ?: workout.sportName.takeIf { it.isNotBlank() }
            ?: workout.workoutName

    fun hasAnyEndpoint(workout: WorkoutData): Boolean =
        workout.startLatLng != null || workout.endLatLng != null

    fun applyClusterState(
        current: WorkoutData,
        cluster: WorkoutCluster,
        formattedName: String,
        preserveManualName: Boolean
    ): WorkoutData = current.copy(
        clusterId = cluster.id,
        clusterName = cluster.name,
        workoutName = if (preserveManualName) current.workoutName else formattedName,
        sportId = cluster.probableSportId,
        bSportType = cluster.bSportType
    )

    fun unassignClusterState(
        current: WorkoutData,
        recomputeFallback: Boolean
    ): WorkoutData = current.copy(
        clusterId = -1L,
        clusterName = null,
        workoutName = if (recomputeFallback) resolveUnassignedFallbackName(current) else current.workoutName
    )

    fun createNewClusterState(
        current: WorkoutData,
        trimmedName: String,
        resolvedWorkoutName: String,
        preserveManualName: Boolean
    ): WorkoutData = current.copy(
        clusterName = trimmedName,
        workoutName = if (preserveManualName) current.workoutName else resolvedWorkoutName
    )

    suspend fun resolveLieblingsorteAutoName(
        context: Context,
        workout: WorkoutData,
        ioDispatcher: CoroutineDispatcher
    ): String? {
        val startPos = workout.startLatLng
        val endPos = workout.endLatLng
        return withContext(ioDispatcher) {
            runCatchingCancellable {
                val knownLocationsRepo = KnownLocationsRepository.getInstance(context)
                val startLoc = startPos?.let { knownLocationsRepo.getLocationByCoordinate(it)?.toLegacyMyLocation() }
                val endLoc = endPos?.let { knownLocationsRepo.getLocationByCoordinate(it)?.toLegacyMyLocation() }
                val endpointDistance = if (startPos != null && endPos != null) {
                    WorkoutClusterEngine.distanceBetween(startPos, endPos)
                } else {
                    Float.MAX_VALUE
                }
                WorkoutAutoNamingHelper.generateWorkoutName(
                    context = context,
                    sportType = workout.bSportType,
                    startLocation = startLoc,
                    endLocation = endLoc,
                    distanceBetweenEndpoints = endpointDistance,
                    distanceTotalMeters = workout.totalDistance
                )?.takeIf { it.isNotBlank() }
            }.getOrNull()
        }
    }
}
