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
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.exporter.BaseExporter
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.migration.parsers.WorkoutTimestampParser
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * Domain descriptor of an existing workout matched as a duplicate merge candidate (`REQ-MIG-063.1`).
 */
data class MatchedWorkoutTarget(
    val workoutId: Long,
    val fileBaseName: String,
    val workoutName: String?,
    val timeStart: String?,
    val sportId: Long,
    val bSportType: BSportType,
    val gcData: String?,
    val clusterId: Long,
    val totalDistanceM: Double,
    val activeTimeS: Int,
    val source: WorkoutSource,
    val finished: Boolean,
    val hasExistingMapPolyline: Boolean
)

/**
 * Existing sample row identity and parsed UTC epoch millisecond timestamp (`REQ-MIG-063.2`).
 */
data class ExistingSampleAnchor(
    val rowId: Long,
    val timeEpochMs: Long
)

/**
 * Result of inspecting an existing `WorkoutSamples.db` table prior to merging (`REQ-MIG-063.2`).
 */
data class ExistingSamplesInspection(
    val tableExists: Boolean,
    val totalRowCount: Int,
    val existingColumns: Set<String>,
    val missingSensors: Set<SensorType>,
    val columnsToAdd: List<SensorType>,
    val timeline: List<ExistingSampleAnchor>
)

/**
 * Per-row sensor value assignments computed by `WorkoutSensorMergeEngine` (`REQ-MIG-063.2`).
 */
data class MergedRowUpdate(
    val rowId: Long,
    val values: Map<SensorType, Any>
)

/**
 * Persisted GPS, altitude, and distance streams read back from `WorkoutSamples.db` after a
 * committed merge so summary metrics reflect strictly persisted rows (`REQ-MIG-063.4`).
 */
data class PersistedMergedStreams(
    val points: List<LatLng>,
    val altitudes: List<Double>,
    val distances: List<Double>,
    val startAltitude: Double?,
    val minAltPos: LatLng?,
    val maxAltPos: LatLng?
)

/**
 * Repository encapsulating SQLite persistence for duplicate workout sensor-stream merging
 * (`REQ-MIG-063`, `Rule 2.5` encapsulation, `+0 LoC` on monolith repositories/managers).
 *
 * Exposes strictly domain DTOs and primitives — zero public `Cursor`, `SQLiteDatabase`,
 * `*DatabaseManager`, or `*DbHelper` getters.
 */
class WorkoutSensorMergeRepository private constructor(
    private val appContext: Context,
    private val summariesManagerProvider: () -> WorkoutSummariesDatabaseManager,
    private val samplesManagerProvider: () -> WorkoutSamplesDatabaseManager,
    private val stravaDbProvider: () -> StravaUploadDbHelper,
    private val exportStatusManagerProvider: () -> ExportStatusDatabaseManager,
    private val clusterLockProvider: () -> Any = {
        WorkoutClusterEngine.getInstance(appContext).clusterLock
    }
) {
    private val summariesManager: WorkoutSummariesDatabaseManager
        get() = summariesManagerProvider()

    private val samplesManager: WorkoutSamplesDatabaseManager
        get() = samplesManagerProvider()

    private val stravaDb: StravaUploadDbHelper
        get() = stravaDbProvider()

    private val exportStatusManager: ExportStatusDatabaseManager
        get() = exportStatusManagerProvider()

    /**
     * Resolves an existing workout matching [fileBaseName], exact [timeStart], or same [bSportType]
     * within `±180 s` (`REQ-MIG-031`, `REQ-MIG-063.1`).
     *
     * Unfinished live workouts (`FINISHED = 0`) colliding on [fileBaseName] are returned with
     * `finished = false` so callers skip cleanly without duplicating or mutating active 1-Hz
     * `TrackerService` sessions (`REQ-STB-020.4`).
     */
    fun findMatchingWorkout(
        fileBaseName: String,
        timeStart: String?,
        bSportType: BSportType?
    ): MatchedWorkoutTarget? {
        val db = summariesManager.database

        // 1. Exact FILE_BASE_NAME match (case-insensitive, including unfinished collision guard)
        queryFirstTarget(
            db = db,
            selection = "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE",
            selectionArgs = arrayOf(fileBaseName),
            orderBy = "${WorkoutSummaries.FINISHED} DESC, ${WorkoutSummaries.C_ID} ASC"
        )?.let { return it }

        if (timeStart.isNullOrBlank()) {
            return null
        }

        // 2. Exact TIME_START on FINISHED = 1 workouts
        val finishedPredicate = "${WorkoutSummaries.FINISHED} = 1"
        if (bSportType != null && bSportType != BSportType.UNKNOWN) {
            queryFirstTarget(
                db = db,
                selection = "$finishedPredicate AND ${WorkoutSummaries.TIME_START} = ? AND ${WorkoutSummaries.B_SPORT} = ?",
                selectionArgs = arrayOf(timeStart, bSportType.name),
                orderBy = "${WorkoutSummaries.C_ID} ASC"
            )?.let { return it }
        }
        queryFirstTarget(
            db = db,
            selection = "$finishedPredicate AND ${WorkoutSummaries.TIME_START} = ?",
            selectionArgs = arrayOf(timeStart),
            orderBy = "${WorkoutSummaries.C_ID} ASC"
        )?.let { return it }

        // 3. ±180 s window on FINISHED = 1 workouts ordered by smallest timestamp delta
        val deltaExpr = "ABS(strftime('%s', ${WorkoutSummaries.TIME_START}) - strftime('%s', ?))"
        val windowSelection = if (bSportType != null && bSportType != BSportType.UNKNOWN) {
            "$finishedPredicate AND ${WorkoutSummaries.B_SPORT} = ? AND ${WorkoutSummaries.TIME_START} IS NOT NULL AND $deltaExpr <= $DUPLICATE_WINDOW_SECONDS"
        } else {
            "$finishedPredicate AND ${WorkoutSummaries.TIME_START} IS NOT NULL AND $deltaExpr <= $DUPLICATE_WINDOW_SECONDS"
        }
        val windowArgs = if (bSportType != null && bSportType != BSportType.UNKNOWN) {
            arrayOf(bSportType.name, timeStart)
        } else {
            arrayOf(timeStart)
        }
        return queryClosestWindowTarget(db, windowSelection, windowArgs, timeStart)
    }

    /**
     * Loads normalized `fileBaseName -> WorkoutSource` map from `WorkoutSummaries` in a single query
     * (`REQ-MIG-063.1`).
     */
    fun loadBaseNameSources(): Map<String, WorkoutSource> {
        val result = HashMap<String, WorkoutSource>()
        val db = summariesManager.database
        db.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.FILE_BASE_NAME, WorkoutSummaries.SOURCE),
            "${WorkoutSummaries.FILE_BASE_NAME} IS NOT NULL",
            null,
            null,
            null,
            null
        ).use { cursor ->
            val nameIdx = cursor.getColumnIndex(WorkoutSummaries.FILE_BASE_NAME)
            val srcIdx = cursor.getColumnIndex(WorkoutSummaries.SOURCE)
            while (cursor.moveToNext()) {
                val rawName = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                if (!rawName.isNullOrBlank()) {
                    val normalized = rawName.trim().lowercase(Locale.ROOT)
                    val src = if (srcIdx >= 0 && !cursor.isNull(srcIdx)) {
                        WorkoutSource.fromString(cursor.getString(srcIdx))
                    } else {
                        WorkoutSource.TRACKED
                    }
                    result[normalized] = src
                }
            }
        }
        return result
    }

    /**
     * Cross-DB in-memory join mapping Strava `activityId -> WorkoutSource` using `StravaUpload.db`
     * and [baseNameSources] loaded from `WorkoutSummaries.db` (`REQ-MIG-063.1`).
     */
    fun loadStravaActivitySources(
        baseNameSources: Map<String, WorkoutSource>
    ): Map<String, WorkoutSource> {
        val result = HashMap<String, WorkoutSource>()
        val db = stravaDb.readableDatabase
        db.query(
            StravaUploadDbHelper.TABLE,
            arrayOf(WorkoutSummaries.FILE_BASE_NAME, StravaUploadDbHelper.ACTIVITY_ID),
            "${StravaUploadDbHelper.ACTIVITY_ID} IS NOT NULL AND ${StravaUploadDbHelper.ACTIVITY_ID} != ''",
            null,
            null,
            null,
            null
        ).use { cursor ->
            val nameIdx = cursor.getColumnIndex(WorkoutSummaries.FILE_BASE_NAME)
            val idIdx = cursor.getColumnIndex(StravaUploadDbHelper.ACTIVITY_ID)
            while (cursor.moveToNext()) {
                val activityId = if (idIdx >= 0) cursor.getString(idIdx)?.trim() else null
                if (activityId.isNullOrEmpty()) continue
                val rawName = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim()?.lowercase(Locale.ROOT) else null
                val source = if (rawName != null) baseNameSources[rawName] else null
                if (source != null) {
                    result[activityId] = source
                }
            }
        }
        return result
    }

    /**
     * Inspects an existing `WorkoutSamples.db` table to find strictly absent sensor streams (0
     * non-null values) and loads the existing `(rowId, timeEpochMs)` timeline (`REQ-MIG-063.2`).
     */
    fun inspectMissingStreamsAndTimeline(
        baseFileName: String,
        candidateSensors: Set<SensorType>
    ): ExistingSamplesInspection {
        if (!samplesManager.existsTable(baseFileName)) {
            return ExistingSamplesInspection(
                tableExists = false,
                totalRowCount = 0,
                existingColumns = emptySet(),
                missingSensors = emptySet(),
                columnsToAdd = emptyList(),
                timeline = emptyList()
            )
        }

        val db = samplesManager.database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val existingColumns = SqliteSchemaUtils.getTableColumnNames(db, table)

        val timeline = ArrayList<ExistingSampleAnchor>()
        val timeQuery = "SELECT ${WorkoutSamplesDbHelper.C_ID}, ${WorkoutSamplesDbHelper.TIME}, " +
            "CAST(strftime('%s', ${WorkoutSamplesDbHelper.TIME}) AS INTEGER) FROM $table " +
            "ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        db.rawQuery(timeQuery, null).use { cursor ->
            while (cursor.moveToNext()) {
                val rowId = cursor.getLong(0)
                val timeStr = if (!cursor.isNull(1)) cursor.getString(1) else null
                val epochSec = if (!cursor.isNull(2)) cursor.getLong(2) else 0L
                val parsedMs = timeStr?.let { WorkoutTimestampParser.parseIsoToEpochMillis(it) }
                    ?: if (epochSec > 0L) epochSec * 1000L else null
                if (parsedMs != null) {
                    timeline.add(ExistingSampleAnchor(rowId = rowId, timeEpochMs = parsedMs))
                }
            }
        }

        val missingSensors = LinkedHashSet<SensorType>()
        val columnsToAdd = ArrayList<SensorType>()

        for (sensor in candidateSensors) {
            val colName = sensor.name
            if (!existingColumns.contains(colName)) {
                missingSensors.add(sensor)
                columnsToAdd.add(sensor)
            } else {
                val checkSql = "SELECT 1 FROM $table WHERE \"$colName\" IS NOT NULL LIMIT 1"
                val hasAnyNonNull = db.rawQuery(checkSql, null).use { it.moveToFirst() }
                if (!hasAnyNonNull) {
                    missingSensors.add(sensor)
                }
            }
        }

        return ExistingSamplesInspection(
            tableExists = true,
            totalRowCount = timeline.size,
            existingColumns = existingColumns,
            missingSensors = missingSensors,
            columnsToAdd = columnsToAdd,
            timeline = timeline
        )
    }

    /**
     * Atomically provisions missing `SensorType` columns via `ALTER TABLE ADD COLUMN` and updates
     * matched sample rows by `_id` inside a single `WorkoutSamples.db` transaction (`REQ-MIG-063.3`).
     */
    fun applyMergedSamplesAtomically(
        baseFileName: String,
        sensorsToWrite: List<SensorType>,
        columnsToAdd: List<SensorType>,
        rowUpdates: List<MergedRowUpdate>
    ): Int {
        if (sensorsToWrite.isEmpty() || rowUpdates.isEmpty()) return 0
        val db = samplesManager.database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        val addedColumns = columnsToAdd.filter { it in sensorsToWrite }
        val updatedRows = db.inTransaction { txDb ->
            for (sensor in addedColumns) {
                SqliteSchemaUtils.addColumnIfNotExists(
                    txDb,
                    table,
                    sensor.name,
                    sqlTypeFor(sensor),
                    null
                )
            }

            val setClause = sensorsToWrite.joinToString(", ") { "\"${it.name}\" = ?" }
            val updateSql = "UPDATE $table SET $setClause WHERE ${WorkoutSamplesDbHelper.C_ID} = ?"
            var count = 0
            txDb.compileStatement(updateSql).use { stmt ->
                for (update in rowUpdates) {
                    stmt.clearBindings()
                    sensorsToWrite.forEachIndexed { idx, sensor ->
                        val bindPos = idx + 1
                        val value = update.values[sensor]
                        if (value == null) {
                            stmt.bindNull(bindPos)
                        } else {
                            when (sensor.sensorValueType) {
                                SensorValueType.INTEGER -> stmt.bindLong(bindPos, (value as Number).toLong())
                                SensorValueType.DOUBLE -> {
                                    val numeric = (value as Number).toDouble()
                                    if (numeric.isFinite()) {
                                        stmt.bindDouble(bindPos, numeric)
                                    } else {
                                        stmt.bindNull(bindPos)
                                    }
                                }
                                SensorValueType.STRING -> stmt.bindString(bindPos, value.toString())
                            }
                        }
                    }
                    stmt.bindLong(sensorsToWrite.size + 1, update.rowId)
                    count += stmt.executeUpdateDelete()
                }
            }
            count
        }
        for (sensor in addedColumns) {
            samplesManager.recordColumnAdded(table, sensor.name)
        }
        return updatedRows
    }

    /**
     * Lossless compensatory rollback resetting newly written (previously 100%-`NULL`) columns back
     * to `NULL` if downstream `WorkoutRr.db` persistence throws (`REQ-MIG-063.3`).
     */
    fun rollbackMergedColumns(
        baseFileName: String,
        sensorsToReset: List<SensorType>
    ) {
        if (sensorsToReset.isEmpty() || !samplesManager.existsTable(baseFileName)) return
        val db = samplesManager.database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val existingCols = SqliteSchemaUtils.getTableColumnNames(db, table)
        val present = sensorsToReset.filter { existingCols.contains(it.name) }
        if (present.isEmpty()) return

        db.inTransaction { txDb ->
            val setNullClause = present.joinToString(", ") { "\"${it.name}\" = NULL" }
            txDb.execSQL("UPDATE $table SET $setNullClause")
        }
    }

    /**
     * Ensures `HRV_DFA_A1`, `HRV_RMSSD`, and `HRV_ARTIFACT_RATE` (`real`) exist in the target
     * `WorkoutSamples.db` table before invoking `HrvPostWorkoutRecomputer` (`REQ-MIG-063.3`).
     */
    fun ensureHrvSampleColumns(baseFileName: String) {
        if (!samplesManager.existsTable(baseFileName)) return
        val db = samplesManager.database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val required = listOf(SensorType.HRV_DFA_A1, SensorType.HRV_RMSSD, SensorType.HRV_ARTIFACT_RATE)
        db.inTransaction { txDb ->
            for (sensor in required) {
                SqliteSchemaUtils.addColumnIfNotExists(txDb, table, sensor.name, "real", null)
            }
        }
    }

    /**
     * Reads persisted merged GPS points (Null-Island filtered), altitudes, and distances directly
     * from `WorkoutSamples.db` (`REQ-MIG-063.4`).
     */
    fun readPersistedMergedTrackAndStreams(baseFileName: String): PersistedMergedStreams {
        if (!samplesManager.existsTable(baseFileName)) {
            return PersistedMergedStreams(emptyList(), emptyList(), emptyList(), null, null, null)
        }
        val db = samplesManager.database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val cols = SqliteSchemaUtils.getTableColumnNames(db, table)

        val hasLat = cols.contains(SensorType.LATITUDE.name)
        val hasLon = cols.contains(SensorType.LONGITUDE.name)
        val hasAlt = cols.contains(SensorType.ALTITUDE.name)
        val hasDist = cols.contains(SensorType.DISTANCE_m.name)

        val selectCols = mutableListOf(WorkoutSamplesDbHelper.C_ID)
        if (hasLat && hasLon) {
            selectCols.add("\"${SensorType.LATITUDE.name}\"")
            selectCols.add("\"${SensorType.LONGITUDE.name}\"")
        }
        if (hasAlt) selectCols.add("\"${SensorType.ALTITUDE.name}\"")
        if (hasDist) selectCols.add("\"${SensorType.DISTANCE_m.name}\"")

        val points = ArrayList<LatLng>()
        val altitudes = ArrayList<Double>()
        val distances = ArrayList<Double>()
        var startAltitude: Double? = null
        var minAltVal = Double.MAX_VALUE
        var maxAltVal = -Double.MAX_VALUE
        var minAltPos: LatLng? = null
        var maxAltPos: LatLng? = null

        val sql = "SELECT ${selectCols.joinToString(", ")} FROM $table ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        db.rawQuery(sql, null).use { cursor ->
            val latIdx = if (hasLat && hasLon) cursor.getColumnIndex(SensorType.LATITUDE.name) else -1
            val lonIdx = if (hasLat && hasLon) cursor.getColumnIndex(SensorType.LONGITUDE.name) else -1
            val altIdx = if (hasAlt) cursor.getColumnIndex(SensorType.ALTITUDE.name) else -1
            val distIdx = if (hasDist) cursor.getColumnIndex(SensorType.DISTANCE_m.name) else -1

            while (cursor.moveToNext()) {
                var validPoint: LatLng? = null
                if (latIdx >= 0 && lonIdx >= 0 && !cursor.isNull(latIdx) && !cursor.isNull(lonIdx)) {
                    val lat = cursor.getDouble(latIdx)
                    val lon = cursor.getDouble(lonIdx)
                    if (!isNullIsland(lat, lon)) {
                        validPoint = LatLng(lat, lon)
                        points.add(validPoint)
                    }
                }
                if (altIdx >= 0 && !cursor.isNull(altIdx)) {
                    val alt = cursor.getDouble(altIdx)
                    if (!alt.isNaN() && alt.isFinite()) {
                        altitudes.add(alt)
                        if (startAltitude == null && validPoint != null) {
                            startAltitude = alt
                        }
                        if (alt < minAltVal) {
                            minAltVal = alt
                            if (validPoint != null) minAltPos = validPoint
                        }
                        if (alt > maxAltVal) {
                            maxAltVal = alt
                            if (validPoint != null) maxAltPos = validPoint
                        }
                    }
                }
                if (distIdx >= 0 && !cursor.isNull(distIdx)) {
                    val dist = cursor.getDouble(distIdx)
                    if (!dist.isNaN() && dist.isFinite()) {
                        distances.add(dist)
                    }
                }
            }
        }

        return PersistedMergedStreams(
            points = points,
            altitudes = altitudes,
            distances = distances,
            startAltitude = startAltitude,
            minAltPos = minAltPos,
            maxAltPos = maxAltPos
        )
    }

    /**
     * Recomputes derived `WorkoutSummaries` extrema, `GC_DATA` OR-merge, `AccumulatedSensors`,
     * and persisted-row streams/map/bounds without ever modifying user-curated metadata
     * (`REQ-MIG-063.4`).
     *
     * @return The newly encoded map polyline if GPS was merged and points exist, else `null`.
     */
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

        // 1. OR-merge GC_DATA flags without clearing existing flags
        val updatedGcData = mergeGcDataFlags(target.gcData, mergedSensors)
        if (updatedGcData != target.gcData) {
            summaryUpdates.put(WorkoutSummaries.GC_DATA, updatedGcData)
        }

        // 2. Altitude-derived streams and ascent/descent strictly from persisted merged rows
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

        // 3. Distance-derived summary fields when previously absent/0 (from explicit DISTANCE_m or GPS geodesic fallback)
        var effectiveTotalDistanceM = target.totalDistanceM
        val effectiveDistances = when {
            distanceAdded && persistedStreams.distances.isNotEmpty() -> persistedStreams.distances
            gpsAdded && target.totalDistanceM <= 0.0 && persistedStreams.distances.isEmpty() && persistedStreams.points.size >= 2 ->
                computeCumulativeDistances(persistedStreams.points)
            else -> emptyList()
        }
        if (effectiveDistances.isNotEmpty() && target.totalDistanceM <= 0.0) {
            val totalDist = effectiveDistances.last()
            if (totalDist.isFinite() && totalDist > 0.0) {
                effectiveTotalDistanceM = totalDist
                summaryUpdates.put(WorkoutSummaries.DISTANCE_TOTAL_m, totalDist)
                if (target.activeTimeS > 0) {
                    val avgSpeed = totalDist / target.activeTimeS
                    if (avgSpeed.isFinite()) {
                        summaryUpdates.put(WorkoutSummaries.SPEED_AVERAGE_mps, avgSpeed)
                    }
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
                val gcWithDistance = mergeGcDataFlags(
                    summaryUpdates.getAsString(WorkoutSummaries.GC_DATA) ?: target.gcData,
                    buildSet {
                        add(SensorType.DISTANCE_m)
                        if (target.activeTimeS > 0) add(SensorType.SPEED_mps)
                    }
                )
                if (gcWithDistance != target.gcData) {
                    summaryUpdates.put(WorkoutSummaries.GC_DATA, gcWithDistance)
                }
            }
        }

        // 4. GPS-derived polyline, bounds, and spatial extrema strictly from persisted merged rows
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

        // 5. Single-pass sample-table aggregate scan BEFORE opening WorkoutSummaries.db write tx (REQ-STB-043.1)
        val extremaSensors = LinkedHashSet<SensorType>()
        for (sensor in mergedSensors) {
            if (sensor in EXTREMA_ELIGIBLE_SENSORS) {
                extremaSensors.add(sensor)
            }
        }
        if (SensorType.SPEED_mps in mergedSensors) {
            extremaSensors.add(SensorType.PACE_spm)
        }
        val computedExtrema = computeSinglePassSensorExtrema(
            target = target,
            extremaSensors = extremaSensors,
            effectiveTotalDistanceM = effectiveTotalDistanceM
        )

        // 6. Commit summaries, sensor extrema, spatial extrema & AccumulatedSensors in ONE WorkoutSummaries.db tx
        summariesManager.database.inTransaction { txDb ->
            if (summaryUpdates.size() > 0) {
                txDb.update(
                    WorkoutSummaries.TABLE,
                    summaryUpdates,
                    "${WorkoutSummaries.C_ID} = ?",
                    arrayOf(target.workoutId.toString())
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
                val sm = summariesManager
                val wId = target.workoutId
                val start = persistedStreams.points.first()
                val end = persistedStreams.points.last()
                sm.updateExtremaValue(txDb, wId, SensorType.LATITUDE, ExtremaType.START, start.latitude, start)
                sm.updateExtremaValue(txDb, wId, SensorType.LONGITUDE, ExtremaType.START, start.longitude, start)
                sm.updateExtremaValue(txDb, wId, SensorType.LATITUDE, ExtremaType.END, end.latitude, end)
                sm.updateExtremaValue(txDb, wId, SensorType.LONGITUDE, ExtremaType.END, end.longitude, end)
                if (apex != null && maxDisp != null && maxDisp.isFinite()) {
                    if (!isNullIsland(apex.latitude, apex.longitude)) {
                        sm.updateExtremaValue(txDb, wId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, maxDisp, apex)
                    }
                }
            }

            if (mergedSensors.isNotEmpty()) {
                upsertAccumulatedSensorTypes(txDb, target.workoutId, mergedSensors)
            }
        }

        return encodedPolyline
    }

    /**
     * Single-pass `WorkoutSamples.db` aggregate scan strictly before `WorkoutSummaries.db` write tx
     * (`REQ-STB-043.1`), preserving `SPEED_mps` distance/time `AVG` and derived `PACE_spm`.
     */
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
        if (querySensors.isEmpty() || !samplesManager.existsTable(baseFileName)) return
        val samplesDb = samplesManager.database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val existingCols = SqliteSchemaUtils.getTableColumnNames(samplesDb, table)
        val present = querySensors.filter { existingCols.contains(it.name) }
        if (present.isEmpty()) return

        val hasPowerCol = existingCols.contains(SensorType.POWER.name)
        val selectExprs = present.flatMap { s ->
            val q = "\"${s.name}\""
            val expr = if (s == SensorType.PEDAL_POWER_BALANCE) {
                val filter = com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
                    .buildSqlCoastingFilter(hasPowerCol)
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
            val base = idx * 3
            readFiniteDouble(cursor, base)?.let { result[sensor to ExtremaType.MIN] = it }
            readFiniteDouble(cursor, base + 1)?.let { result[sensor to ExtremaType.MAX] = it }
            if (sensor != SensorType.SPEED_mps) {
                readFiniteDouble(cursor, base + 2)?.let { result[sensor to ExtremaType.AVG] = it }
            }
        }
    }

    private fun readFiniteDouble(cursor: Cursor, index: Int): Double? =
        if (!cursor.isNull(index)) cursor.getDouble(index).takeIf { it.isFinite() } else null

    /**
     * Direct-`txDb` idempotent `AccumulatedSensors` upsert avoiding `synchronized(summariesManager)`
     * inside an active SQLite transaction (eliminating AB-BA deadlock with `TrackerService`, `REQ-STB-043.1`).
     */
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

    /**
     * Associates [workoutId] with [clusterId] and reconciles cluster hit count / preview paths
     * under `WorkoutClusterEngine.clusterLock` (`REQ-MIG-063.4`, `REQ-STB-043.1`, `+0 LoC` on cluster engine).
     */
    fun assignClusterPreservingMetadata(workoutId: Long, clusterId: Long, polyline: String?) {
        if (workoutId <= 0L || clusterId <= 0L) return
        synchronized(clusterLockProvider()) {
            val clusterRepo = WorkoutClusterRepository.getInstance(appContext)
            val cluster = clusterRepo.getClusterByIdSync(clusterId) ?: return
            val realCount = summariesManager.database.inTransaction { txDb ->
                val values = ContentValues().apply { put(WorkoutSummaries.CLUSTER_ID, clusterId) }
                val idWhere = "${WorkoutSummaries.C_ID} = ?"
                txDb.update(WorkoutSummaries.TABLE, values, idWhere, arrayOf(workoutId.toString()))
                txDb.rawQuery(
                    "SELECT COUNT(*) FROM ${WorkoutSummaries.TABLE} WHERE ${WorkoutSummaries.CLUSTER_ID} = ?",
                    arrayOf(clusterId.toString())
                ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            }
            val updatedPreviews = if (!polyline.isNullOrEmpty() && !cluster.previewPaths.contains(polyline)) {
                (listOf(polyline) + cluster.previewPaths).take(5)
            } else {
                cluster.previewPaths
            }
            val updated = cluster.copy(hitCount = realCount.coerceAtLeast(1), previewPaths = updatedPreviews)
            clusterRepo.updateClusterSync(updated)
        }
    }

    /**
     * Surgically deletes cached derived export files (`FileFormat.isDerivedExportFile()`, preserving
     * `RAW_SENSOR` sidecars per `REQ-EXP-048`) and resets ONLY previously generated local
     * `ExportType.FILE` statuses (`!= UNWANTED` and `!= WAITING`) to `WAITING`.
     * Strictly never mutates `COMMUNITY`/`STRAVA`, `DROPBOX`, `GOOGLE_DRIVE`, or `UNWANTED` rows
     * (`REQ-MIG-063.4`).
     */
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
            val eligible = exportStatusManager.getExportRows(baseFileName).filter { row ->
                val isLocalDerived = row.type == ExportType.FILE && row.format.isDerivedExportFile()
                val needsReset = row.status != ExportStatus.UNWANTED && row.status != ExportStatus.WAITING
                isLocalDerived && needsReset
            }
            for (row in eligible) {
                val values = ContentValues()
                values.put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.WAITING.name)
                values.put(ExportStatusDatabaseManager.ANSWER, "")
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

    private fun queryFirstTarget(
        db: SQLiteDatabase,
        selection: String,
        selectionArgs: Array<String>,
        orderBy: String
    ): MatchedWorkoutTarget? {
        db.query(
            WorkoutSummaries.TABLE,
            TARGET_PROJECTION,
            selection,
            selectionArgs,
            null,
            null,
            orderBy,
            "1"
        ).use { cursor ->
            return if (cursor.moveToFirst()) mapTargetFromCursor(cursor) else null
        }
    }

    private fun queryClosestWindowTarget(
        db: SQLiteDatabase,
        selection: String,
        selectionArgs: Array<String>,
        targetTimeStart: String
    ): MatchedWorkoutTarget? {
        val targetMs = WorkoutTimestampParser.parseIsoToEpochMillis(targetTimeStart) ?: return null
        val maxDeltaMs = DUPLICATE_WINDOW_SECONDS * 1000L
        var bestTarget: MatchedWorkoutTarget? = null
        var bestDeltaMs = Long.MAX_VALUE
        db.query(
            WorkoutSummaries.TABLE,
            TARGET_PROJECTION,
            selection,
            selectionArgs,
            null,
            null,
            "${WorkoutSummaries.C_ID} ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val candidate = mapTargetFromCursor(cursor)
                val candidateMs = candidate?.timeStart?.let { WorkoutTimestampParser.parseIsoToEpochMillis(it) }
                val delta = if (candidate != null && candidateMs != null) {
                    abs(candidateMs - targetMs)
                } else {
                    Long.MAX_VALUE
                }
                if (delta <= maxDeltaMs && delta < bestDeltaMs) {
                    bestDeltaMs = delta
                    bestTarget = candidate
                }
            }
        }
        return bestTarget
    }

    private fun mapTargetFromCursor(cursor: Cursor): MatchedWorkoutTarget? {
        val id = cursor.getLong(0)
        val baseName = if (!cursor.isNull(1)) cursor.getString(1) else null
        if (id <= 0L || baseName.isNullOrBlank()) return null
        val workoutName = if (!cursor.isNull(2)) cursor.getString(2) else null
        val timeStart = if (!cursor.isNull(3)) cursor.getString(3) else null
        val sportId = if (!cursor.isNull(4)) cursor.getLong(4) else -1L
        val bSportStr = if (!cursor.isNull(5)) cursor.getString(5) else null
        val bSport = try {
            if (bSportStr.isNullOrBlank()) BSportType.UNKNOWN else BSportType.valueOf(bSportStr)
        } catch (_: IllegalArgumentException) {
            BSportType.UNKNOWN
        }
        val gcData = if (!cursor.isNull(6)) cursor.getString(6) else null
        val clusterId = if (!cursor.isNull(7)) cursor.getLong(7) else -1L
        val totalDistance = if (!cursor.isNull(8)) cursor.getDouble(8) else 0.0
        val activeTime = if (!cursor.isNull(9)) cursor.getInt(9) else 0
        val sourceStr = if (!cursor.isNull(10)) cursor.getString(10) else null
        val finished = if (!cursor.isNull(11)) cursor.getInt(11) == 1 else false
        val polyline = if (!cursor.isNull(12)) cursor.getString(12) else null

        return MatchedWorkoutTarget(
            workoutId = id,
            fileBaseName = baseName,
            workoutName = workoutName,
            timeStart = timeStart,
            sportId = sportId,
            bSportType = bSport,
            gcData = gcData,
            clusterId = clusterId,
            totalDistanceM = totalDistance,
            activeTimeS = activeTime,
            source = WorkoutSource.fromString(sourceStr),
            finished = finished,
            hasExistingMapPolyline = !polyline.isNullOrBlank()
        )
    }

    companion object {
        private const val TAG = "WorkoutSensorMergeRepo"
        private const val DUPLICATE_WINDOW_SECONDS = 180
        private val EXTREMA_AGGREGATE_TYPES = listOf(ExtremaType.MIN, ExtremaType.MAX, ExtremaType.AVG)

        private val TARGET_PROJECTION = arrayOf(
            WorkoutSummaries.C_ID,
            WorkoutSummaries.FILE_BASE_NAME,
            WorkoutSummaries.WORKOUT_NAME,
            WorkoutSummaries.TIME_START,
            WorkoutSummaries.SPORT_ID,
            WorkoutSummaries.B_SPORT,
            WorkoutSummaries.GC_DATA,
            WorkoutSummaries.CLUSTER_ID,
            WorkoutSummaries.DISTANCE_TOTAL_m,
            WorkoutSummaries.TIME_ACTIVE_s,
            WorkoutSummaries.SOURCE,
            WorkoutSummaries.FINISHED,
            WorkoutSummaries.MAP_POLYLINE
        )

        internal val EXTREMA_ELIGIBLE_SENSORS: Set<SensorType> = setOf(
            SensorType.HR,
            SensorType.CADENCE,
            SensorType.POWER,
            SensorType.SPEED_mps,
            SensorType.ALTITUDE,
            SensorType.TEMPERATURE,
            SensorType.VERTICAL_OSCILLATION,
            SensorType.GROUND_CONTACT_TIME,
            SensorType.GROUND_CONTACT_BALANCE,
            SensorType.STEP_LENGTH,
            SensorType.VERTICAL_RATIO,
            SensorType.PEDAL_POWER_BALANCE,
            SensorType.PEDAL_SMOOTHNESS,
            SensorType.PEDAL_SMOOTHNESS_L,
            SensorType.PEDAL_SMOOTHNESS_R,
            SensorType.TORQUE,
            SensorType.TORQUE_EFFECTIVENESS_L,
            SensorType.TORQUE_EFFECTIVENESS_R,
            SensorType.RADAR_THREAT_COUNT,
            SensorType.RADAR_VEHICLE_COUNT,
            SensorType.RADAR_APPROACH_SPEED_mps,
            SensorType.RADAR_PASSING_DISTANCE_m,
            SensorType.RADAR_LARGE_VEHICLE_COUNT
        )

        @Volatile
        private var instance: WorkoutSensorMergeRepository? = null

        @Volatile
        private var testOverride: WorkoutSensorMergeRepository? = null

        @JvmStatic
        fun getInstance(context: Context): WorkoutSensorMergeRepository {
            testOverride?.let { return it }
            val appCtx = try {
                context.applicationContext ?: context
            } catch (_: Exception) {
                context
            }
            val current = instance
            if (current != null && current.appContext === appCtx) {
                return current
            }
            return synchronized(this) {
                testOverride?.let { return it }
                val locked = instance
                if (locked != null && locked.appContext === appCtx) {
                    locked
                } else {
                    WorkoutSensorMergeRepository(
                        appContext = appCtx,
                        summariesManagerProvider = { WorkoutSummariesDatabaseManager.getInstance(appCtx) },
                        samplesManagerProvider = { WorkoutSamplesDatabaseManager.getInstance(appCtx) },
                        stravaDbProvider = { StravaUploadDbHelper.getInstance(appCtx) },
                        exportStatusManagerProvider = { ExportStatusDatabaseManager.getInstance(appCtx) }
                    ).also { instance = it }
                }
            }
        }

        @JvmStatic
        @VisibleForTesting
        fun resetForTesting(newInstance: WorkoutSensorMergeRepository? = null) {
            synchronized(this) {
                testOverride = newInstance
                instance = newInstance
            }
        }

        @VisibleForTesting
        internal fun createForTesting(
            appContext: Context,
            summariesManagerProvider: () -> WorkoutSummariesDatabaseManager,
            samplesManagerProvider: () -> WorkoutSamplesDatabaseManager,
            stravaDbProvider: () -> StravaUploadDbHelper = { StravaUploadDbHelper.getInstance(appContext) },
            exportStatusManagerProvider: () -> ExportStatusDatabaseManager = {
                ExportStatusDatabaseManager.getInstance(appContext)
            },
            clusterLockProvider: () -> Any = { WorkoutClusterEngine.getInstance(appContext).clusterLock }
        ): WorkoutSensorMergeRepository = WorkoutSensorMergeRepository(
            appContext, summariesManagerProvider, samplesManagerProvider,
            stravaDbProvider, exportStatusManagerProvider, clusterLockProvider
        )

        internal fun sqlTypeFor(sensor: SensorType): String = when (sensor.sensorValueType) {
            SensorValueType.INTEGER -> "int"
            SensorValueType.DOUBLE -> "real"
            SensorValueType.STRING -> "text"
        }

        internal fun isNullIsland(lat: Double, lng: Double): Boolean =
            !lat.isFinite() || !lng.isFinite() || (abs(lat) < 1e-5 && abs(lng) < 1e-5)

        /**
         * Computes cumulative geodesic distances in meters along [points] (matching
         * `LegacyImportEngine.calculateCumulativeDistance` via `Location.distanceBetween`).
         */
        internal fun computeCumulativeDistances(points: List<LatLng>): List<Double> {
            if (points.size < 2) return emptyList()
            val cumulative = ArrayList<Double>(points.size)
            cumulative.add(0.0)
            var total = 0.0
            val results = FloatArray(1)
            for (i in 1 until points.size) {
                val p1 = points[i - 1]
                val p2 = points[i]
                android.location.Location.distanceBetween(p1.latitude, p1.longitude, p2.latitude, p2.longitude, results)
                if (results[0].isFinite() && results[0] > 0f) {
                    total += results[0].toDouble()
                }
                cumulative.add(total)
            }
            return cumulative
        }

        internal fun computeCumulativeDistanceMeters(points: List<LatLng>): Double =
            computeCumulativeDistances(points).lastOrNull() ?: 0.0

        internal fun mergeGcDataFlags(existingGcData: String?, mergedSensors: Set<SensorType>): String {
            val base = if (!existingGcData.isNullOrEmpty() && existingGcData.length >= MySensorManager.EMPTY_GC_DATA.length) {
                existingGcData
            } else {
                MySensorManager.EMPTY_GC_DATA
            }
            val sb = StringBuilder(base)
            sb.setCharAt(0, 'T')
            if (SensorType.DISTANCE_m in mergedSensors) sb.setCharAt(1, 'D')
            if (SensorType.SPEED_mps in mergedSensors) sb.setCharAt(2, 'S')
            if (SensorType.POWER in mergedSensors) sb.setCharAt(3, 'P')
            if (SensorType.HR in mergedSensors) sb.setCharAt(4, 'H')
            if (SensorType.CADENCE in mergedSensors) sb.setCharAt(5, 'C')
            if (SensorType.TORQUE in mergedSensors) sb.setCharAt(6, 'N')
            if (SensorType.ALTITUDE in mergedSensors) sb.setCharAt(7, 'A')
            if (SensorType.LATITUDE in mergedSensors && SensorType.LONGITUDE in mergedSensors) sb.setCharAt(8, 'G')
            return sb.toString()
        }
    }
}
