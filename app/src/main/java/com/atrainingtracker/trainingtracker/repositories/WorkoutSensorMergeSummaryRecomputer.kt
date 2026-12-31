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

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.PedalPowerBalanceSqlFilter
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.exporter.BaseExporter
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng
import java.io.File

/**
 * Focused collaborator owning post-merge summary/extrema recomputation, cluster reconciliation,
 * and surgical derived-export invalidation extracted from [WorkoutSensorMergeRepository]
 * (`REQ-MIG-063.4`, `REQ-STB-043.1`, `REQ-ARC-011.3`).
 */
@Suppress("LongParameterList")
internal class WorkoutSensorMergeSummaryRecomputer(
    private val appContext: Context,
    private val summariesManagerProvider: () -> WorkoutSummariesDatabaseManager,
    private val summariesDbProvider: () -> SQLiteDatabase,
    private val samplesTableExistsProvider: (String) -> Boolean,
    private val samplesDbProvider: () -> SQLiteDatabase,
    private val exportStatusManagerProvider: () -> ExportStatusDatabaseManager,
    private val clusterLockProvider: () -> Any
) {
    /**
     * Recomputes derived `WorkoutSummaries` extrema, `GC_DATA` OR-merge, `AccumulatedSensors`,
     * and persisted-row streams/map/bounds without ever modifying user-curated metadata (`REQ-MIG-063.4`).
     */
    @Suppress("CyclomaticComplexMethod", "LongMethod")
    fun recomputeMergedSummaries(
        target: MatchedWorkoutTarget,
        mergedSensors: Set<SensorType>,
        persistedStreams: PersistedMergedStreams,
        gpsAdded: Boolean,
        altitudeAdded: Boolean,
        distanceAdded: Boolean,
        apex: LatLng?,
        maxDisp: Double?
    ): String? {
        val summaryUpdates = ContentValues()

        val updatedGcData = WorkoutSensorMergeRepository.mergeGcDataFlags(target.gcData, mergedSensors)
        if (updatedGcData != target.gcData) {
            summaryUpdates.put(WorkoutSummaries.GC_DATA, updatedGcData)
        }

        if (altitudeAdded && persistedStreams.altitudes.isNotEmpty()) {
            val ascentDescent = StreamSummaryCalculator.computeAscentDescentMovingAverage(
                persistedStreams.altitudes,
                StreamSummaryCalculator.DEFAULT_MOVING_AVERAGE_WINDOW
            )
            summaryUpdates.put(WorkoutSummaries.ASCENDING, ascentDescent.ascending.toInt())
            summaryUpdates.put(WorkoutSummaries.DESCENDING, ascentDescent.descending.toInt())
            val altStream = StreamSummaryCalculator.encodeDoubleStream(
                StreamSummaryCalculator.subsampleAnchorPreserving(
                    persistedStreams.altitudes,
                    StreamSummaryCalculator.DEFAULT_LEGACY_STRIDE
                )
            )
            if (!altStream.isNullOrBlank()) {
                summaryUpdates.put(WorkoutSummaries.ALTITUDE_STREAM, altStream)
            }
        }

        var effectiveTotalDistanceM = target.totalDistanceM
        val canDeriveGpsDist = gpsAdded && target.totalDistanceM <= 0.0 && persistedStreams.distances.isEmpty()
        val effectiveDistances = when {
            distanceAdded && persistedStreams.distances.isNotEmpty() -> persistedStreams.distances
            canDeriveGpsDist && persistedStreams.points.size >= 2 ->
                WorkoutSensorMergeRepository.computeCumulativeDistances(persistedStreams.points)
            else -> emptyList()
        }
        val totalDist = effectiveDistances.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        if (totalDist != null && target.totalDistanceM <= 0.0) {
            effectiveTotalDistanceM = totalDist
            summaryUpdates.put(WorkoutSummaries.DISTANCE_TOTAL_m, totalDist)
            val avgSpeed = if (target.activeTimeS > 0) totalDist / target.activeTimeS else Double.NaN
            if (avgSpeed.isFinite()) {
                summaryUpdates.put(WorkoutSummaries.SPEED_AVERAGE_mps, avgSpeed)
            }
            val distStream = StreamSummaryCalculator.encodeDoubleStream(
                StreamSummaryCalculator.subsampleAnchorPreserving(
                    effectiveDistances,
                    StreamSummaryCalculator.DEFAULT_LEGACY_STRIDE
                )
            )
            if (!distStream.isNullOrBlank()) {
                summaryUpdates.put(WorkoutSummaries.DISTANCE_STREAM, distStream)
            }
            val distSensors = if (target.activeTimeS > 0) {
                setOf(SensorType.DISTANCE_m, SensorType.SPEED_mps)
            } else {
                setOf(SensorType.DISTANCE_m)
            }
            val gcWithDistance = WorkoutSensorMergeRepository.mergeGcDataFlags(
                summaryUpdates.getAsString(WorkoutSummaries.GC_DATA) ?: target.gcData,
                distSensors
            )
            if (gcWithDistance != target.gcData) {
                summaryUpdates.put(WorkoutSummaries.GC_DATA, gcWithDistance)
            }
        }

        var encodedPolyline: String? = null
        if (gpsAdded && persistedStreams.points.isNotEmpty()) {
            encodedPolyline = StreamSummaryCalculator.encodePolyline(
                persistedStreams.points,
                StreamSummaryCalculator.DEFAULT_POLYLINE_SIMPLIFY_TOLERANCE_M
            ) ?: ""
            summaryUpdates.put(WorkoutSummaries.MAP_POLYLINE, encodedPolyline)
            val bounds = StreamSummaryCalculator.computeBounds(persistedStreams.points)
            if (bounds != null) {
                summaryUpdates.put(WorkoutSummaries.BOUND_MIN_LAT, bounds.minLat)
                summaryUpdates.put(WorkoutSummaries.BOUND_MIN_LNG, bounds.minLng)
                summaryUpdates.put(WorkoutSummaries.BOUND_MAX_LAT, bounds.maxLat)
                summaryUpdates.put(WorkoutSummaries.BOUND_MAX_LNG, bounds.maxLng)
            }
        }

        val extremaSensors = LinkedHashSet<SensorType>()
        for (sensor in mergedSensors) {
            if (sensor in WorkoutSensorMergeRepository.EXTREMA_ELIGIBLE_SENSORS) {
                extremaSensors.add(sensor)
            }
        }
        if (SensorType.SPEED_mps in mergedSensors) {
            extremaSensors.add(SensorType.PACE_spm)
        }
        val computedExtrema = computeSinglePassSensorExtrema(target, extremaSensors, effectiveTotalDistanceM)
        val summariesManager = summariesManagerProvider()
        summariesDbProvider().inTransaction { txDb ->
            if (summaryUpdates.size() > 0) {
                txDb.update(
                    WorkoutSummaries.TABLE, summaryUpdates,
                    "${WorkoutSummaries.C_ID} = ?", arrayOf(target.workoutId.toString())
                )
            }

            for ((key, value) in computedExtrema) {
                if (!value.isFinite()) continue
                val (sensor, type) = key
                val pos = when {
                    sensor == SensorType.ALTITUDE && type == ExtremaType.MIN -> persistedStreams.minAltPos
                    sensor == SensorType.ALTITUDE && type == ExtremaType.MAX -> persistedStreams.maxAltPos
                    else -> null
                }
                summariesManager.updateExtremaValue(txDb, target.workoutId, sensor, type, value, pos)
            }

            if (gpsAdded && persistedStreams.points.isNotEmpty()) {
                persistGpsEndpointExtrema(
                    summariesManager, txDb, target.workoutId, persistedStreams.points, apex, maxDisp
                )
            }

            if (mergedSensors.isNotEmpty()) {
                upsertAccumulatedSensorTypes(txDb, target.workoutId, mergedSensors)
            }
        }

        return encodedPolyline
    }

    @Suppress("LongParameterList")
    private fun persistGpsEndpointExtrema(
        summariesManager: WorkoutSummariesDatabaseManager,
        txDb: SQLiteDatabase,
        workoutId: Long,
        points: List<LatLng>,
        apex: LatLng?,
        maxDisp: Double?
    ) {
        val start = points.first()
        val end = points.last()
        summariesManager.updateExtremaValue(
            txDb, workoutId, SensorType.LATITUDE, ExtremaType.START, start.latitude, start
        )
        summariesManager.updateExtremaValue(
            txDb, workoutId, SensorType.LONGITUDE, ExtremaType.START, start.longitude, start
        )
        summariesManager.updateExtremaValue(
            txDb, workoutId, SensorType.LATITUDE, ExtremaType.END, end.latitude, end
        )
        summariesManager.updateExtremaValue(
            txDb, workoutId, SensorType.LONGITUDE, ExtremaType.END, end.longitude, end
        )
        val validApex = apex?.takeUnless { WorkoutSensorMergeRepository.isNullIsland(it.latitude, it.longitude) }
        val validDisp = maxDisp?.takeIf { it.isFinite() }
        if (validApex != null && validDisp != null) {
            summariesManager.updateExtremaValue(
                txDb, workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, validDisp, validApex
            )
        }
    }

    private fun computeSinglePassSensorExtrema(
        target: MatchedWorkoutTarget,
        extremaSensors: Set<SensorType>,
        effectiveTotalDistanceM: Double
    ): Map<Pair<SensorType, ExtremaType>, Double> {
        if (extremaSensors.isEmpty()) return emptyMap()
        val result = LinkedHashMap<Pair<SensorType, ExtremaType>, Double>()
        querySampleAggregates(target.fileBaseName, extremaSensors.filter { it != SensorType.PACE_spm }, result)

        val validDist = effectiveTotalDistanceM.isFinite() && effectiveTotalDistanceM >= 0.0
        if (SensorType.SPEED_mps in extremaSensors && validDist && target.activeTimeS > 0) {
            val avgSpeed = effectiveTotalDistanceM / target.activeTimeS
            if (avgSpeed.isFinite()) result[SensorType.SPEED_mps to ExtremaType.AVG] = avgSpeed
        }
        if (SensorType.PACE_spm in extremaSensors) {
            derivePaceExtrema(result)
        }
        return result
    }

    private fun derivePaceExtrema(result: MutableMap<Pair<SensorType, ExtremaType>, Double>) {
        for (type in EXTREMA_AGGREGATE_TYPES) {
            val speed = result[SensorType.SPEED_mps to type]
            val pace = if (speed != null && speed.isFinite() && speed > 0.0) 1.0 / speed else Double.NaN
            if (pace.isFinite()) result[SensorType.PACE_spm to type] = pace
        }
    }

    private fun querySampleAggregates(
        baseFileName: String,
        querySensors: List<SensorType>,
        result: MutableMap<Pair<SensorType, ExtremaType>, Double>
    ) {
        if (querySensors.isEmpty() || !samplesTableExistsProvider(baseFileName)) return
        val samplesDb = samplesDbProvider()
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val existingCols = SqliteSchemaUtils.getTableColumnNames(samplesDb, table)
        val present = querySensors.filter { existingCols.contains(it.name) }
        if (present.isEmpty()) return

        val hasPowerCol = existingCols.contains(SensorType.POWER.name)
        val selectExprs = present.flatMap { s ->
            val q = "\"${s.name}\""
            val expr = if (s == SensorType.PEDAL_POWER_BALANCE) {
                val filter = PedalPowerBalanceSqlFilter.buildSqlCoastingFilter(hasPowerCol)
                "CASE WHEN $filter THEN $q END"
            } else {
                q
            }
            listOf("MIN($expr)", "MAX($expr)", "AVG($expr)")
        }
        samplesDb.rawQuery("SELECT ${selectExprs.joinToString(", ")} FROM $table", null).use { cursor ->
            if (cursor.moveToFirst()) populateRowExtrema(cursor, present, result)
        }
    }

    private fun populateRowExtrema(
        cursor: Cursor,
        present: List<SensorType>,
        result: MutableMap<Pair<SensorType, ExtremaType>, Double>
    ) {
        present.forEachIndexed { idx, sensor ->
            val base = idx * AGGREGATE_COLUMNS_PER_SENSOR
            readFiniteDouble(cursor, base)?.let { result[sensor to ExtremaType.MIN] = it }
            readFiniteDouble(cursor, base + 1)?.let { result[sensor to ExtremaType.MAX] = it }
            if (sensor != SensorType.SPEED_mps) {
                readFiniteDouble(cursor, base + 2)?.let { result[sensor to ExtremaType.AVG] = it }
            }
        }
    }

    private fun readFiniteDouble(cursor: Cursor, index: Int): Double? =
        if (!cursor.isNull(index)) cursor.getDouble(index).takeIf { it.isFinite() } else null

    private fun upsertAccumulatedSensorTypes(txDb: SQLiteDatabase, workoutId: Long, sensorTypes: Iterable<SensorType>) {
        if (workoutId <= 0L) return
        val existing = HashSet<String>()
        txDb.query(
            WorkoutSummaries.TABLE_ACCUMULATED_SENSORS, arrayOf(WorkoutSummaries.SENSOR_TYPE),
            "${WorkoutSummaries.WORKOUT_ID}=?", arrayOf(workoutId.toString()), null, null, null
        ).use { cursor ->
            val colIdx = cursor.getColumnIndex(WorkoutSummaries.SENSOR_TYPE)
            while (colIdx >= 0 && cursor.moveToNext()) {
                val name = if (!cursor.isNull(colIdx)) cursor.getString(colIdx) else null
                if (name != null) existing.add(name)
            }
        }
        val cv = ContentValues().apply { put(WorkoutSummaries.WORKOUT_ID, workoutId) }
        for (sensor in sensorTypes) {
            if (existing.add(sensor.name)) {
                cv.put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                txDb.insertOrThrow(WorkoutSummaries.TABLE_ACCUMULATED_SENSORS, null, cv)
            }
        }
    }

    /** Associates [workoutId] with [clusterId] and reconciles cluster hit count / preview paths (`REQ-MIG-063.4`). */
    fun assignClusterPreservingMetadata(workoutId: Long, clusterId: Long, polyline: String?) {
        if (workoutId <= 0L || clusterId <= 0L) return
        synchronized(clusterLockProvider()) {
            val clusterRepo = WorkoutClusterRepository.getInstance(appContext)
            val cluster = clusterRepo.getClusterByIdSync(clusterId) ?: return
            val realCount = summariesDbProvider().inTransaction { txDb ->
                val values = ContentValues().apply { put(WorkoutSummaries.CLUSTER_ID, clusterId) }
                val idWhere = "${WorkoutSummaries.C_ID} = ?"
                txDb.update(WorkoutSummaries.TABLE, values, idWhere, arrayOf(workoutId.toString()))
                txDb.rawQuery(
                    "SELECT COUNT(*) FROM ${WorkoutSummaries.TABLE} WHERE ${WorkoutSummaries.CLUSTER_ID} = ?",
                    arrayOf(clusterId.toString())
                ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            }
            val updatedPreviews = if (!polyline.isNullOrEmpty() && !cluster.previewPaths.contains(polyline)) {
                (listOf(polyline) + cluster.previewPaths).take(MAX_CLUSTER_PREVIEW_PATHS)
            } else cluster.previewPaths
            clusterRepo.updateClusterSync(
                cluster.copy(hitCount = realCount.coerceAtLeast(1), previewPaths = updatedPreviews)
            )
        }
    }

    /** Surgically deletes derived export files and resets local `ExportType.FILE` rows (`REQ-MIG-063.4`). */
    fun invalidateDerivedFileExportsPreservingCommunityStatus(baseFileName: String) {
        if (!ExportStatusDatabaseManager.isValidFileBaseName(baseFileName)) return
        deleteDerivedExportFiles(baseFileName)
        resetLocalDerivedExportRows(baseFileName)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun deleteDerivedExportFiles(baseFileName: String) {
        val baseDir = try {
            BaseExporter.getBaseDirFile(appContext)
        } catch (e: Exception) {
            Log.w(TAG, "Failed resolving export base dir for $baseFileName: ${e.message}")
            null
        }
        if (baseDir == null || baseDir.path.isNullOrEmpty()) return
        for (format in FileFormat.values()) {
            if (!format.isDerivedExportFile() || format.fileEnding.isEmpty()) continue
            try {
                File(baseDir, "${format.dirName}${File.separator}$baseFileName${format.fileEnding}")
                    .takeIf { it.exists() }?.delete()
                if (format == FileFormat.STRAVA) {
                    File(baseDir, "${format.dirName}${File.separator}$baseFileName.tcx")
                        .takeIf { it.exists() }?.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed deleting derived export cache for $format / $baseFileName: ${e.message}")
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun resetLocalDerivedExportRows(baseFileName: String) {
        val resetAny = try {
            val exportStatusManager = exportStatusManagerProvider()
            val eligible = exportStatusManager.getExportRows(baseFileName).filter { row ->
                val isLocalDerived = row.type == ExportType.FILE && row.format.isDerivedExportFile()
                val needsReset = row.status != ExportStatus.UNWANTED && row.status != ExportStatus.WAITING
                isLocalDerived && needsReset
            }
            val values = ContentValues().apply {
                put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.WAITING.name)
                put(ExportStatusDatabaseManager.ANSWER, "")
            }
            for (row in eligible) {
                exportStatusManager.updateExportStatus(values, baseFileName, ExportType.FILE, row.format)
            }
            eligible.isNotEmpty()
        } catch (e: Exception) {
            Log.w(TAG, "Failed surgical local export status reset for $baseFileName: ${e.message}")
            false
        }
        if (resetAny) {
            try {
                ExportStatusChangedBroadcaster.broadcastExportStatusChanged(appContext, baseFileName)
            } catch (e: Exception) {
                Log.w(TAG, "Failed broadcasting export status change for $baseFileName: ${e.message}")
            }
        }
    }

    companion object {
        private const val TAG = "MergeSummaryRecomputer"
        private const val AGGREGATE_COLUMNS_PER_SENSOR = 3
        private const val MAX_CLUSTER_PREVIEW_PATHS = 5
        private val EXTREMA_AGGREGATE_TYPES = listOf(ExtremaType.MIN, ExtremaType.MAX, ExtremaType.AVG)
    }
}
