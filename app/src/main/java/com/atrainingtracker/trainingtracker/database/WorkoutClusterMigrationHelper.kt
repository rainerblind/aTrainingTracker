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

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil

/**
 * Legacy apex healing, centroid repair, and route-learning routines extracted from [WorkoutClusterEngine].
 */
internal object WorkoutClusterMigrationHelper {
    private const val TAG = "WorkoutClusterEngine"
    private const val CLOSED_LOOP_THRESHOLD_M = 150f
    private const val APEX_HEAL_DELTA_M = 25f
    private const val MIN_ROUTE_POINTS = 2
    private const val LAT_MIN_INIT = 90.0
    private const val LAT_MAX_INIT = -90.0
    private const val LNG_MIN_INIT = 180.0
    private const val LNG_MAX_INIT = -180.0

    fun healAllClusterCentroidsAndPreviews(engine: WorkoutClusterEngine, context: Context): Int {
        return synchronized(engine.clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val allClusters = engine.dbGateway.getAllClusters()
            val modified = ArrayList<WorkoutCluster>()
            for (cluster in allClusters) {
                val recomputed = WorkoutClusterReconciler.recomputeClusterFromMembers(
                    context = context,
                    workoutRepo = workoutRepo,
                    cluster = cluster,
                    preserveLifetimeHitCount = true,
                    removedCount = 0,
                ).cluster
                if (recomputed != cluster) {
                    modified.add(recomputed)
                }
            }
            if (modified.isNotEmpty()) {
                engine.storagePort.runInTransaction {
                    modified.forEach { engine.dbGateway.updateCluster(it) }
                }
            }
            modified.size
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun healLegacyPointToPointApexes(engine: WorkoutClusterEngine, context: Context): Int {
        return synchronized(engine.clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val affectedClusterIds = mutableSetOf<Long>()
            var healedCount = 0

            try {
                workoutRepo.forEachWorkoutPolylineCandidate { candidate ->
                    if (healSingleWorkoutApex(engine, workoutRepo, candidate)) {
                        healedCount++
                        if (candidate.clusterId > 0L) {
                            affectedClusterIds.add(candidate.clusterId)
                        }
                    }
                }
                for (clusterId in affectedClusterIds) {
                    recomputeAffectedClusterCentroid(engine, workoutRepo, clusterId)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to heal legacy point-to-point apexes", e)
            }
            healedCount
        }
    }

    private fun healSingleWorkoutApex(
        engine: WorkoutClusterEngine,
        workoutRepo: ClusterWorkoutDataPort,
        candidate: WorkoutPolylineCandidateDto,
    ): Boolean {
        val workoutId = candidate.workoutId
        val polyline = candidate.polyline
        val start = if (polyline != null) {
            workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START)
        } else {
            null
        }
        val end = if (start != null) {
            workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END)
        } else {
            null
        }
        val isOpenRoute = start != null && end != null &&
            WorkoutClusterEngine.distanceBetween(start, end) >= CLOSED_LOOP_THRESHOLD_M
        if (!isOpenRoute || polyline == null) return false

        val points = PolyUtil.decode(polyline)
        val trueApex = if (points.isNotEmpty()) engine.findApexFromPoints(start, points, end) else null
        val recordedApex = if (trueApex != null) {
            workoutRepo.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        } else {
            null
        }
        val needsHeal = trueApex != null && (
            recordedApex == null || WorkoutClusterEngine.distanceBetween(recordedApex, trueApex) > APEX_HEAL_DELTA_M
        )
        if (needsHeal) {
            val trueDisp = WorkoutClusterEngine.distanceBetween(start, trueApex).toDouble()
            workoutRepo.updateExtremaValue(
                workoutId,
                SensorType.LINE_DISTANCE_m,
                ExtremaType.MAX,
                trueDisp,
                trueApex,
            )
        }
        return needsHeal
    }

    private fun recomputeAffectedClusterCentroid(
        engine: WorkoutClusterEngine,
        workoutRepo: ClusterWorkoutDataPort,
        clusterId: Long,
    ) {
        val cluster = engine.dbGateway.getClusterById(clusterId) ?: return
        var count = 0
        var sumStartLat = 0.0
        var sumStartLng = 0.0
        var sumEndLat = 0.0
        var sumEndLng = 0.0
        var sumApexLat = 0.0
        var sumApexLng = 0.0
        var sumDist = 0.0

        workoutRepo.forEachWorkoutDistanceCandidateForCluster(clusterId) { candidate ->
            val wId = candidate.workoutId
            val s = workoutRepo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.START)
            val e = workoutRepo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.END)
            val a = workoutRepo.getExtremaPosition(wId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) ?: e
            if (s != null && e != null && a != null) {
                sumStartLat += s.latitude
                sumStartLng += s.longitude
                sumEndLat += e.latitude
                sumEndLng += e.longitude
                sumApexLat += a.latitude
                sumApexLng += a.longitude
                sumDist += candidate.distance
                count++
            }
        }

        if (count > 0) {
            engine.dbGateway.updateCluster(
                cluster.copy(
                    startLat = sumStartLat / count,
                    startLng = sumStartLng / count,
                    endLat = sumEndLat / count,
                    endLng = sumEndLng / count,
                    maxDispLat = sumApexLat / count,
                    maxDispLng = sumApexLng / count,
                    refDistance = sumDist / count,
                ),
            )
        }
    }

    fun learnFromRouteInternal(
        engine: WorkoutClusterEngine,
        route: RouteWithPath,
        deferredStartAnchors: MutableSet<LatLng>? = null,
    ): Long {
        return synchronized(engine.clusterLock) {
            val path = route.path
            if (path.size < MIN_ROUTE_POINTS) return -1L
            val start = path.first().latLng
            val end = path.last().latLng
            val distance = route.summary.distance

            var minLat = LAT_MIN_INIT
            var maxLat = LAT_MAX_INIT
            var minLng = LNG_MIN_INIT
            var maxLng = LNG_MAX_INIT
            val pathPoints = path.map { it.latLng }
            val apex = engine.findApexFromPoints(start, pathPoints, end)
            path.forEach { point ->
                val lat = point.latLng.latitude
                val lon = point.latLng.longitude
                if (lat < minLat) minLat = lat
                if (lat > maxLat) maxLat = lat
                if (lon < minLng) minLng = lon
                if (lon > maxLng) maxLng = lon
            }
            val sportId = SportTypeDatabaseManager.getSportTypeId(route.summary.bSportType)
            engine.learnFromWorkoutInternal(
                start = start,
                end = end,
                apex = apex,
                distance = distance,
                userSpecifiedName = route.summary.name,
                userSportId = sportId,
                minLat = minLat,
                minLng = minLng,
                maxLat = maxLat,
                maxLng = maxLng,
                workoutPolyline = pathPoints,
                deferredStartAnchors = deferredStartAnchors,
            )
        }
    }
}
