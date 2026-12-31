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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterReconciler
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummaryRowDto
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import java.util.Locale

internal object WorkoutClusterPreviewQueryHelper {

    internal class Phase2ClusterRefreshBatch(
        val linkedClusterIds: Set<Long>,
        val linkedRoutePathsByCluster: Map<Long, List<PathPoint>>,
        val recentPreviewsByCluster: Map<Long, List<String>>
    )

    internal fun loadClusterWorkoutsWithBatchMetadata(
        db: SQLiteDatabase,
        mapper: WorkoutDataMapper,
        batchMetadataLoader: BatchMetadataLoader,
        selection: String,
        args: Array<String>?
    ): List<WorkoutData> {
        val workouts = mutableListOf<WorkoutData>()
        db.query(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            null,
            selection,
            args,
            null,
            null,
            "${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START} DESC"
        ).use { cursor ->
            if (!cursor.moveToFirst()) return emptyList()
            val snapshots = mutableListOf<WorkoutDataMapper.RawCursorSnapshot>()
            do {
                snapshots.add(mapper.readRowSnapshot(WorkoutSummaryRowDto.fromCursor(cursor)))
            } while (cursor.moveToNext())
            val batchMetadata = batchMetadataLoader.loadForSnapshots(snapshots)
            for (snapshot in snapshots) {
                workouts.add(mapper.fromSnapshot(snapshot, batchMetadata, reconcile = false))
            }
        }
        return workouts
    }

    internal fun loadPhase2RefreshBatch(
        rawClusters: List<WorkoutCluster>,
        actualCounts: Map<Long, Int>,
        routesDb: RoutesDatabaseManager,
        summariesDb: SQLiteDatabase
    ): Phase2ClusterRefreshBatch {
        val linkedClusterIds = routesDb.getLinkedClusterIds()
        val clusterIdsNeedingPreviews = rawClusters.mapNotNull { cluster ->
            val realCount = actualCounts[cluster.id] ?: 0
            val preservedHitCount = if (realCount > 0) maxOf(cluster.hitCount, realCount) else 0
            val hasPreviews = realCount > 0 && cluster.previewPaths.isNotEmpty()
            if (!hasPreviews && preservedHitCount > 0) cluster.id else null
        }
        val linkedNeedingPaths = clusterIdsNeedingPreviews.filter { it in linkedClusterIds }
        val linkedRoutePaths = if (linkedNeedingPaths.isNotEmpty()) {
            routesDb.getRoutePathsForClusterIds(linkedNeedingPaths)
        } else {
            emptyMap()
        }
        val recentPreviews = loadBatchPreviewPolylines(summariesDb, clusterIdsNeedingPreviews)
        return Phase2ClusterRefreshBatch(linkedClusterIds, linkedRoutePaths, recentPreviews)
    }

    private fun loadBatchPreviewPolylines(
        db: SQLiteDatabase,
        clusterIds: List<Long>
    ): Map<Long, List<String>> {
        if (clusterIds.isEmpty()) return emptyMap()
        val result = LinkedHashMap<Long, MutableList<String>>(clusterIds.size)
        val clusterCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID
        val polyCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.MAP_POLYLINE
        val projection = arrayOf(clusterCol, polyCol)
        val orderBy = "${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START} DESC"
        for (chunkArgs in SqliteSchemaUtils.chunkLongIdsAsStrings(clusterIds)) {
            val placeholders = SqliteSchemaUtils.buildInPlaceholders(chunkArgs.size)
            val selection = "$clusterCol IN ($placeholders) AND $polyCol IS NOT NULL AND $polyCol != ''"
            db.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                projection,
                selection,
                chunkArgs,
                null,
                null,
                orderBy,
                null
            ).use { cursor -> collectClusterPreviewRows(cursor, result) }
        }
        return result
    }

    private fun collectClusterPreviewRows(
        cursor: Cursor,
        result: MutableMap<Long, MutableList<String>>
    ) {
        while (cursor.moveToNext()) {
            val clusterId = cursor.getLong(0)
            val list = result.getOrPut(clusterId) { ArrayList(WorkoutClusterReconciler.MAX_PREVIEW_PATHS) }
            val polyline = if (list.size < WorkoutClusterReconciler.MAX_PREVIEW_PATHS) cursor.getString(1) else null
            if (!polyline.isNullOrEmpty()) {
                list.add(polyline)
            }
        }
    }

    internal fun findCandidateClustersForWorkout(
        context: Context,
        workout: WorkoutData,
        allClustersProvider: () -> List<WorkoutCluster>
    ): List<Pair<WorkoutCluster, Double>> {
        val start = workout.startLatLng
        val end = workout.endLatLng
        val apex = workout.maxDisplacementLatLng
        if (start != null && end != null && apex != null) {
            return WorkoutClusterEngine.getInstance(context)
                .getClusterScores(
                    start = start,
                    end = end,
                    apex = apex,
                    distance = workout.totalDistance,
                    workoutName = workout.workoutName,
                    workoutSportType = workout.bSportType,
                    minAltPos = workout.minAltitudeLatLng,
                    maxAltPos = workout.maxAltitudeLatLng,
                    workoutPolyline = StreamSummaryCalculator.decodePolylineOrNull(workout.mapPolyline),
                    minAltValue = workout.minAltitude,
                    maxAltValue = workout.maxAltitude
                )
        }
        return allClustersProvider()
            .sortedWith(
                compareByDescending<WorkoutCluster> { it.bSportType == workout.bSportType }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            .map { it to Double.NaN }
    }
}
