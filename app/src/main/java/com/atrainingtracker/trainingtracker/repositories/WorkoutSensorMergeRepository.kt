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
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.migration.parsers.WorkoutTimestampParser
import com.google.android.gms.maps.model.LatLng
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

    private val summaryRecomputer = WorkoutSensorMergeSummaryRecomputer(
        appContext = appContext,
        summariesManagerProvider = summariesManagerProvider,
        summariesDbProvider = { summariesManager.database },
        samplesTableExistsProvider = { baseFileName -> samplesManager.existsTable(baseFileName) },
        samplesDbProvider = { samplesManager.database },
        exportStatusManagerProvider = exportStatusManagerProvider,
        clusterLockProvider = clusterLockProvider
    )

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

    /** Loads persisted workout base names, Strava IDs, and source provenance (`REQ-ARC-013.2`). */
    fun loadExistingWorkoutIdentifiers(): ExistingWorkoutIdentifiers {
        val baseNameSources = runCatching { loadBaseNameSources() }.getOrElse { emptyMap() }
        val baseNames = baseNameSources.keys.ifEmpty {
            runCatching { summariesManager.allFileBaseNames }.getOrElse { emptySet() }
        }
        val stravaIdSources = runCatching { loadStravaActivitySources(baseNameSources) }.getOrElse { emptyMap() }
        val stravaIds = runCatching { stravaDb.allActivityIds }.getOrElse { stravaIdSources.keys }
        return ExistingWorkoutIdentifiers(baseNames, stravaIds, baseNameSources, stravaIdSources)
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

    /** Recomputes derived `WorkoutSummaries` extrema, `GC_DATA`, `AccumulatedSensors` and streams (`REQ-MIG-063.4`). */
    @Suppress("LongParameterList")
    fun recomputeMergedSummaries(
        target: MatchedWorkoutTarget, mergedSensors: Set<SensorType>, persistedStreams: PersistedMergedStreams,
        gpsAdded: Boolean, altitudeAdded: Boolean, distanceAdded: Boolean, apex: LatLng?, maxDisp: Double?
    ): String? = summaryRecomputer.recomputeMergedSummaries(
        target, mergedSensors, persistedStreams, gpsAdded, altitudeAdded, distanceAdded, apex, maxDisp
    )

    /** Associates [workoutId] with [clusterId] and reconciles cluster hit count / preview paths (`REQ-MIG-063.4`). */
    fun assignClusterPreservingMetadata(workoutId: Long, clusterId: Long, polyline: String?) =
        summaryRecomputer.assignClusterPreservingMetadata(workoutId, clusterId, polyline)

    /** Surgically deletes cached derived export files and resets local `ExportType.FILE` rows (`REQ-MIG-063.4`). */
    fun invalidateDerivedFileExportsPreservingCommunityStatus(baseFileName: String) =
        summaryRecomputer.invalidateDerivedFileExportsPreservingCommunityStatus(baseFileName)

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
        private const val DUPLICATE_WINDOW_SECONDS = 180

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
