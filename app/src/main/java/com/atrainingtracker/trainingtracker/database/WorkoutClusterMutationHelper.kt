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

    private data class SplitWorkoutSnapshot(
        val workoutId: Long,
        val originalClusterId: Long,
        val originalExportName: String?
    )

    private data class CreatedSplitVariant(
        val clusterId: Long,
        val uniqueName: String,
        val hasCounter: Boolean,
        val workouts: List<ClusterWorkoutSnapshot>
    )

    @Suppress("TooGenericExceptionCaught")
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
                val sourceWorkoutIds = workoutPort.getWorkoutIdsForCluster(sourceId)
                val sourceRouteIds = routesPort.getRouteIdsForCluster(sourceId)

                // Phase 1 (Referencing DB #1): WorkoutSummaries.db standalone tx
                workoutPort.runInTransaction { workoutPort.reassignClusterWorkouts(sourceId, targetId) }

                // Phase 2 (Referencing DB #2): Routes.db standalone tx with Phase 1 compensation
                try {
                    routesPort.runInTransaction { routesPort.reassignClusterRoutes(sourceId, targetId) }
                } catch (e: Exception) {
                    rollbackWorkouts(e, workoutPort, sourceWorkoutIds, sourceId)
                    throw e
                }

                // Phase 3 (Referenced DB FINAL COMMIT): RouteClusters.db standalone tx with Phase 2 & 1 compensation
                try {
                    val updatedCluster = synthesizeMergedCluster(
                        context, workoutPort, sourceCluster, targetCluster, targetId,
                    )
                    engine.storagePort.runInTransaction {
                        engine.dbGateway.updateCluster(updatedCluster)
                        engine.dbGateway.deleteClusterRowInTransaction(sourceId)
                    }
                } catch (e: Exception) {
                    rollbackRoutes(e, routesPort, sourceRouteIds, sourceId)
                    rollbackWorkouts(e, workoutPort, sourceWorkoutIds, sourceId)
                    throw e
                }
                true
            }
        }
    }

    private fun rollbackWorkouts(e: Exception, port: ClusterWorkoutDataPort, ids: List<Long>, clusterId: Long) {
        if (ids.isNotEmpty()) compensate(e) { port.runInTransaction { port.reassignWorkoutsToCluster(ids, clusterId) } }
    }

    private fun rollbackRoutes(e: Exception, port: ClusterRoutesPort, ids: List<Long>, clusterId: Long) {
        if (ids.isNotEmpty()) compensate(e) { port.runInTransaction { port.reassignRoutesToCluster(ids, clusterId) } }
    }

    private fun rollbackCreatedClusters(e: Exception, engine: WorkoutClusterEngine, ids: List<Long>) =
        compensate(e) {
            engine.storagePort.runInTransaction { ids.forEach(engine.dbGateway::deleteClusterRowInTransaction) }
        }

    @Suppress("TooGenericExceptionCaught")
    private fun compensate(primary: Exception, action: () -> Unit) {
        try {
            action()
        } catch (ce: Exception) {
            primary.addSuppressed(ce)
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

    @Suppress("TooGenericExceptionCaught")
    fun splitCluster(
        engine: WorkoutClusterEngine,
        context: Context,
        primaryClusterId: Long,
        variantsToSplit: List<Pair<String, List<ClusterWorkoutSnapshot>>>,
        renameWorkouts: Boolean,
    ): List<Long> = synchronized(engine.clusterLock) {
        val primaryCluster = engine.dbGateway.getClusterById(primaryClusterId)
        val validVariants = variantsToSplit.mapNotNull { (rawName, workouts) ->
            val cleanBase = WorkoutClusterEngine.stripHitCount(rawName).trim()
            if (workouts.isEmpty() || cleanBase.isEmpty()) null else cleanBase to workouts
        }
        if (primaryCluster == null || validVariants.isEmpty()) {
            emptyList()
        } else {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val originalSnapshots = captureSplitWorkoutSnapshots(workoutRepo, validVariants, renameWorkouts)

            // Phase 1: Insert newly created split clusters in standalone RouteClusters.db tx
            val createdVariants = mutableListOf<CreatedSplitVariant>()
            engine.storagePort.runInTransaction {
                for ((cleanBase, workouts) in validVariants) {
                    val uniqueName = engine.findUniqueClusterName(cleanBase)
                    val newCluster = buildSplitClusterModel(context, primaryCluster, uniqueName, workouts)
                    val newId = engine.dbGateway.insertCluster(newCluster)
                    check(newId > 0L) { "Failed to insert split cluster '$uniqueName'" }
                    createdVariants.add(CreatedSplitVariant(newId, uniqueName, newCluster.hasCounter, workouts))
                }
            }
            val createdIds = createdVariants.map { it.clusterId }

            // Phase 2: Reassign split workouts in standalone WorkoutSummaries.db tx (compensate Phase 1 on failure)
            val allSplitWorkoutIds = mutableSetOf<Long>()
            try {
                workoutRepo.runInTransaction {
                    applySplitWorkoutUpdates(context, workoutRepo, createdVariants, renameWorkouts, allSplitWorkoutIds)
                }
            } catch (e: Exception) {
                rollbackCreatedClusters(e, engine, createdIds)
                throw e
            }

            // Phase 3: Reconcile primary cluster from surviving members and persist in standalone RouteClusters.db tx
            try {
                val recomputedPrimary = WorkoutClusterReconciler.recomputeClusterFromMembers(
                    context = context,
                    workoutRepo = workoutRepo,
                    cluster = primaryCluster,
                    preserveLifetimeHitCount = false,
                    removedCount = allSplitWorkoutIds.size,
                )
                engine.storagePort.runInTransaction { engine.dbGateway.updateCluster(recomputedPrimary.cluster) }
            } catch (e: Exception) {
                compensate(e) { restoreSplitWorkoutSnapshots(workoutRepo, originalSnapshots, renameWorkouts) }
                rollbackCreatedClusters(e, engine, createdIds)
                throw e
            }
            createdIds
        }
    }

    private fun captureSplitWorkoutSnapshots(
        workoutRepo: ClusterWorkoutDataPort,
        validVariants: List<Pair<String, List<ClusterWorkoutSnapshot>>>,
        renameWorkouts: Boolean,
    ): List<SplitWorkoutSnapshot> {
        val seen = HashSet<Long>()
        val snapshots = mutableListOf<SplitWorkoutSnapshot>()
        for ((_, workouts) in validVariants) {
            for (w in workouts) {
                if (seen.add(w.id)) {
                    snapshots.add(
                        SplitWorkoutSnapshot(
                            workoutId = w.id,
                            originalClusterId = workoutRepo.getWorkoutClusterId(w.id),
                            originalExportName = if (renameWorkouts) workoutRepo.getWorkoutName(w.id) else null,
                        )
                    )
                }
            }
        }
        return snapshots
    }

    private fun applySplitWorkoutUpdates(
        context: Context,
        workoutRepo: ClusterWorkoutDataPort,
        createdVariants: List<CreatedSplitVariant>,
        renameWorkouts: Boolean,
        allSplitWorkoutIds: MutableSet<Long>,
    ) {
        for (variant in createdVariants) {
            variant.workouts.sortedBy { it.startTimeS }.forEachIndexed { index, w ->
                allSplitWorkoutIds.add(w.id)
                val values = ContentValues().apply {
                    put("clusterId", variant.clusterId)
                    if (renameWorkouts) {
                        put(
                            "exportName",
                            WorkoutClusterEngine.formatClusterWorkoutName(
                                context,
                                variant.uniqueName,
                                index + 1,
                                variant.hasCounter,
                            ),
                        )
                    }
                }
                workoutRepo.updateWorkoutSummary(w.id, values)
            }
        }
    }

    private fun restoreSplitWorkoutSnapshots(
        workoutRepo: ClusterWorkoutDataPort,
        snapshots: List<SplitWorkoutSnapshot>,
        renameWorkouts: Boolean,
    ) {
        if (snapshots.isEmpty()) return
        workoutRepo.runInTransaction {
            for (snap in snapshots) {
                val values = ContentValues().apply {
                    put("clusterId", snap.originalClusterId)
                    if (renameWorkouts) {
                        val name = snap.originalExportName
                        if (name != null) put("exportName", name) else putNull("exportName")
                    }
                }
                workoutRepo.updateWorkoutSummary(snap.workoutId, values)
            }
        }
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
