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

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.content.Context
import com.google.android.gms.maps.model.LatLng

/**
 * Structural cluster mutation operations (anchor recalculation, merge, split, manual creation)
 * extracted from [WorkoutClusterEngine].
 */
internal object WorkoutClusterMutationHelper {
    private const val LAT_MIN_INIT = 90.0
    private const val LAT_MAX_INIT = -90.0
    private const val LNG_MIN_INIT = 180.0
    private const val LNG_MAX_INIT = -180.0
    private const val MAX_MERGED_PREVIEW_PATHS = 10
    private const val MAX_SPLIT_PREVIEW_PATHS = 5

    private class BoundsAccumulator {
        var minLat = LAT_MIN_INIT
        var maxLat = LAT_MAX_INIT
        var minLng = LNG_MIN_INIT
        var maxLng = LNG_MAX_INIT
        var hasPoints = false

        fun include(bounds: WorkoutBoundsDto) {
            bounds.minLat?.let {
                minLat = minOf(minLat, it)
                hasPoints = true
            }
            bounds.maxLat?.let { maxLat = maxOf(maxLat, it) }
            bounds.minLng?.let { minLng = minOf(minLng, it) }
            bounds.maxLng?.let { maxLng = maxOf(maxLng, it) }
        }
    }

    fun recalculateClusterAnchors(engine: WorkoutClusterEngine, context: Context, cluster: WorkoutCluster) {
        synchronized(engine.clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val acc = BoundsAccumulator()
            workoutRepo.forEachWorkoutBoundsForCluster(cluster.id) { bounds -> acc.include(bounds) }

            val refreshed = cluster.copy(
                minLat = if (acc.hasPoints) acc.minLat else null,
                minLng = if (acc.hasPoints) acc.minLng else null,
                maxLat = if (acc.hasPoints) acc.maxLat else null,
                maxLng = if (acc.hasPoints) acc.maxLng else null,
            )
            engine.dbGateway.updateCluster(refreshed)

            val mostFrequentSport = workoutRepo.getMostFrequentSportIdForCluster(refreshed.id)
            if (mostFrequentSport != -1L) {
                val bSport = ClusterPersistencePorts.resolveSportTypePort(context).getBSportType(mostFrequentSport)
                engine.dbGateway.updateCluster(
                    refreshed.copy(probableSportId = mostFrequentSport, bSportType = bSport),
                )
            }
        }
    }

    fun mergeClusters(engine: WorkoutClusterEngine, context: Context, sourceId: Long, targetId: Long): Boolean {
        if (sourceId <= 0L || targetId <= 0L || sourceId == targetId) return false
        return synchronized(engine.clusterLock) {
            val sourceCluster = engine.dbGateway.getClusterById(sourceId)
            val targetCluster = engine.dbGateway.getClusterById(targetId)
            if (sourceCluster == null || targetCluster == null) {
                false
            } else {
                val workoutPort = ClusterWorkoutDataPortRegistry.resolve(context)
                val routesPort = ClusterPersistencePorts.resolveRoutesPort(context)
                workoutPort.runInTransaction {
                    routesPort.runInTransaction {
                        engine.storagePort.runInTransaction {
                            workoutPort.reassignClusterWorkouts(sourceId, targetId)
                            routesPort.reassignClusterRoutes(sourceId, targetId)

                            val updatedCluster = synthesizeMergedCluster(
                                context = context,
                                workoutPort = workoutPort,
                                sourceCluster = sourceCluster,
                                targetCluster = targetCluster,
                                targetId = targetId,
                            )
                            engine.dbGateway.updateCluster(updatedCluster)
                            engine.dbGateway.deleteCluster(sourceId)
                        }
                    }
                }
                true
            }
        }
    }

    private fun synthesizeMergedCluster(
        context: Context,
        workoutPort: ClusterWorkoutDataPort,
        sourceCluster: WorkoutCluster,
        targetCluster: WorkoutCluster,
        targetId: Long,
    ): WorkoutCluster {
        val nSource = sourceCluster.hitCount
        val nTarget = targetCluster.hitCount
        val totalHits = nSource + nTarget
        if (totalHits <= 0) return targetCluster

        val wSrc = nSource.toDouble() / totalHits
        val wTgt = nTarget.toDouble() / totalHits
        val mostFrequentSport = workoutPort.getMostFrequentSportIdForCluster(targetId)
        val sportId = if (mostFrequentSport != -1L) mostFrequentSport else targetCluster.probableSportId
        val bSport = ClusterPersistencePorts.resolveSportTypePort(context).getBSportType(sportId)

        return targetCluster.copy(
            hitCount = totalHits,
            startLat = targetCluster.startLat * wTgt + sourceCluster.startLat * wSrc,
            startLng = targetCluster.startLng * wTgt + sourceCluster.startLng * wSrc,
            endLat = targetCluster.endLat * wTgt + sourceCluster.endLat * wSrc,
            endLng = targetCluster.endLng * wTgt + sourceCluster.endLng * wSrc,
            maxDispLat = targetCluster.maxDispLat * wTgt + sourceCluster.maxDispLat * wSrc,
            maxDispLng = targetCluster.maxDispLng * wTgt + sourceCluster.maxDispLng * wSrc,
            refDistance = targetCluster.refDistance * wTgt + sourceCluster.refDistance * wSrc,
            minAltLat = weightedBlend(targetCluster.minAltLat, sourceCluster.minAltLat, wTgt, wSrc),
            minAltLng = weightedBlend(targetCluster.minAltLng, sourceCluster.minAltLng, wTgt, wSrc),
            maxAltLat = weightedBlend(targetCluster.maxAltLat, sourceCluster.maxAltLat, wTgt, wSrc),
            maxAltLng = weightedBlend(targetCluster.maxAltLng, sourceCluster.maxAltLng, wTgt, wSrc),
            minLat = listOfNotNull(targetCluster.minLat, sourceCluster.minLat).minOrNull(),
            maxLat = listOfNotNull(targetCluster.maxLat, sourceCluster.maxLat).maxOrNull(),
            minLng = listOfNotNull(targetCluster.minLng, sourceCluster.minLng).minOrNull(),
            maxLng = listOfNotNull(targetCluster.maxLng, sourceCluster.maxLng).maxOrNull(),
            previewPaths = (targetCluster.previewPaths + sourceCluster.previewPaths)
                .distinct()
                .take(MAX_MERGED_PREVIEW_PATHS),
            probableSportId = sportId,
            bSportType = bSport,
        )
    }

    private fun weightedBlend(a: Double?, b: Double?, weightA: Double, weightB: Double): Double? =
        if (a != null && b != null) a * weightA + b * weightB else a ?: b

    fun splitCluster(
        engine: WorkoutClusterEngine,
        context: Context,
        primaryClusterId: Long,
        variantsToSplit: List<Pair<String, List<ClusterWorkoutSnapshot>>>,
        renameWorkouts: Boolean,
    ): List<Long> = synchronized(engine.clusterLock) {
        val primaryCluster = engine.dbGateway.getClusterById(primaryClusterId)
        if (primaryCluster == null || variantsToSplit.isEmpty()) {
            emptyList()
        } else {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val createdClusterIds = mutableListOf<Long>()
            val allSplitWorkoutIds = mutableSetOf<Long>()

            workoutRepo.runInTransaction {
                engine.storagePort.runInTransaction {
                    for ((rawName, workouts) in variantsToSplit) {
                        val createdId = createSplitVariantCluster(
                            engine = engine,
                            context = context,
                            workoutRepo = workoutRepo,
                            primaryCluster = primaryCluster,
                            rawName = rawName,
                            workouts = workouts,
                            renameWorkouts = renameWorkouts,
                            allSplitWorkoutIds = allSplitWorkoutIds,
                        )
                        if (createdId != null) {
                            createdClusterIds.add(createdId)
                        }
                    }

                    engine.recomputeAndPersistCluster(
                        context = context,
                        workoutRepo = workoutRepo,
                        clusterId = primaryClusterId,
                        preserveLifetimeHitCount = false,
                        removedCount = allSplitWorkoutIds.size,
                    )
                }
            }
            createdClusterIds
        }
    }

    @Suppress("LongParameterList")
    private fun createSplitVariantCluster(
        engine: WorkoutClusterEngine,
        context: Context,
        workoutRepo: ClusterWorkoutDataPort,
        primaryCluster: WorkoutCluster,
        rawName: String,
        workouts: List<ClusterWorkoutSnapshot>,
        renameWorkouts: Boolean,
        allSplitWorkoutIds: MutableSet<Long>,
    ): Long? {
        val cleanBase = WorkoutClusterEngine.stripHitCount(rawName).trim()
        if (workouts.isEmpty() || cleanBase.isEmpty()) return null

        val uniqueName = engine.findUniqueClusterName(cleanBase)
        val newCluster = buildSplitClusterModel(context, primaryCluster, uniqueName, workouts)
        val newClusterId = engine.dbGateway.insertCluster(newCluster)
        check(newClusterId > 0L) { "Failed to insert split cluster '$uniqueName'" }

        workouts.sortedBy { it.startTimeS }.forEachIndexed { index, w ->
            allSplitWorkoutIds.add(w.id)
            val values = ContentValues().apply {
                put("clusterId", newClusterId)
                if (renameWorkouts) {
                    put(
                        "exportName",
                        WorkoutClusterEngine.formatClusterWorkoutName(
                            context,
                            uniqueName,
                            index + 1,
                            newCluster.hasCounter,
                        ),
                    )
                }
            }
            workoutRepo.updateWorkoutSummary(w.id, values)
        }
        return newClusterId
    }

    private fun buildSplitClusterModel(
        context: Context,
        primaryCluster: WorkoutCluster,
        uniqueName: String,
        workouts: List<ClusterWorkoutSnapshot>,
    ): WorkoutCluster {
        val mostFrequentSport = workouts.groupBy { it.sportId }.maxByOrNull { it.value.size }?.key
            ?: primaryCluster.probableSportId
        val bSport = ClusterPersistencePorts.resolveSportTypePort(context).getBSportType(mostFrequentSport)
        return WorkoutCluster(
            name = uniqueName,
            probableSportId = mostFrequentSport,
            startLat = workouts.mapNotNull { it.startLatLng?.latitude }.averageOrFallback(primaryCluster.startLat),
            startLng = workouts.mapNotNull { it.startLatLng?.longitude }.averageOrFallback(primaryCluster.startLng),
            endLat = workouts.mapNotNull { it.endLatLng?.latitude }.averageOrFallback(primaryCluster.endLat),
            endLng = workouts.mapNotNull { it.endLatLng?.longitude }.averageOrFallback(primaryCluster.endLng),
            maxDispLat = workouts.mapNotNull { (it.maxDisplacementLatLng ?: it.endLatLng)?.latitude }
                .averageOrFallback(primaryCluster.maxDispLat),
            maxDispLng = workouts.mapNotNull { (it.maxDisplacementLatLng ?: it.endLatLng)?.longitude }
                .averageOrFallback(primaryCluster.maxDispLng),
            refDistance = workouts.map { it.totalDistance }.averageOrFallback(primaryCluster.refDistance),
            hitCount = workouts.size,
            bSportType = bSport,
            minLat = workouts.mapNotNull { it.minLat }.minOrNull(),
            minLng = workouts.mapNotNull { it.minLng }.minOrNull(),
            maxLat = workouts.mapNotNull { it.maxLat }.maxOrNull(),
            maxLng = workouts.mapNotNull { it.maxLng }.maxOrNull(),
            minAltLat = workouts.mapNotNull { it.minAltitudeLatLng?.latitude }.averageOrNull(),
            minAltLng = workouts.mapNotNull { it.minAltitudeLatLng?.longitude }.averageOrNull(),
            maxAltLat = workouts.mapNotNull { it.maxAltitudeLatLng?.latitude }.averageOrNull(),
            maxAltLng = workouts.mapNotNull { it.maxAltitudeLatLng?.longitude }.averageOrNull(),
            previewPaths = workouts.mapNotNull { it.mapPolyline.takeIf { p -> p.isNotEmpty() } }
                .distinct()
                .take(MAX_SPLIT_PREVIEW_PATHS),
            hasCounter = primaryCluster.hasCounter,
        )
    }

    private fun List<Double>.averageOrNull(): Double? = average().takeIf { !it.isNaN() }

    private fun List<Double>.averageOrFallback(fallback: Double): Double = averageOrNull() ?: fallback

    @Suppress("LongParameterList")
    fun manuallyCreateCluster(
        engine: WorkoutClusterEngine,
        appContext: Context,
        name: String,
        sportId: Long,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        distance: Double,
    ): Long {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return -1L
        return synchronized(engine.clusterLock) {
            val uniqueName = engine.findUniqueClusterName(trimmedName)
            if (uniqueName.isEmpty()) {
                -1L
            } else {
                engine.dbGateway.insertCluster(
                    WorkoutCluster(
                        name = uniqueName,
                        probableSportId = sportId,
                        startLat = start.latitude,
                        startLng = start.longitude,
                        endLat = end.latitude,
                        endLng = end.longitude,
                        maxDispLat = apex.latitude,
                        maxDispLng = apex.longitude,
                        refDistance = distance,
                        hitCount = 0,
                        bSportType = ClusterPersistencePorts.resolveSportTypePort(appContext).getBSportType(sportId),
                    ),
                )
            }
        }
    }

    fun isDefaultName(appContext: Context, name: String): Boolean {
        val format = appContext.getString(com.atrainingtracker.R.string.cluster_default_name_format)
        val unknownMfg = appContext.getString(com.atrainingtracker.R.string.unknown_manufacturer)
        val parts = format.split("%s")
        if (parts.size < 2) return name.contains(unknownMfg)
        val prefix = parts[0]
        val suffix = parts[1]
        val isMatch = when {
            prefix.isNotEmpty() && suffix.isNotEmpty() -> name.startsWith(prefix) && name.endsWith(suffix)
            prefix.isNotEmpty() -> name.startsWith(prefix)
            suffix.isNotEmpty() -> name.endsWith(suffix)
            else -> false
        }
        return isMatch || name.contains(unknownMfg)
    }
}
