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
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.ExtremaUpdateRecord
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.atrainingtracker.util.EnumUtils
import com.google.android.gms.maps.model.LatLng

/**
 * Extracted SQLite schema-upgrade and historical backfill collaborator for
 * [WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper] (`REQ-DAT-055.5`, `ATT-10139`).
 *
 * Preserves every `ATT-10977` / `ATT-10978` migration, transaction, and null-safety invariant.
 */
internal object WorkoutSummariesMigrationHelper {

    private const val TAG = "WorkoutSummariesMig"
    private const val V4 = 4
    private const val V5 = 5
    private const val V10 = 10
    private const val V11 = 11
    private const val V13 = 13
    private const val V14 = 14
    private const val V16 = 16
    private const val V17 = 17
    private const val V19 = 19
    private const val V20 = 20
    private const val V21 = 21
    private const val V22 = 22
    private const val V23 = 23
    private const val V24 = 24
    private const val V25 = 25
    private const val V26 = 26
    private const val V27 = 27
    private const val V28 = 28
    private const val V29 = 29
    private const val V30 = 30
    private const val V31 = 31
    private const val V32 = 32
    private const val V33 = 33
    private const val V34 = 34
    private const val V35 = 35
    private const val V36 = 36
    private const val V37 = 37
    private const val V38 = 38
    private const val V39 = 39

    @JvmStatic
    fun upgrade(db: SQLiteDatabase, oldVersion: Int) {
        upgradeLegacyVersions(db, oldVersion)
        upgradeSpatialAndMetadataVersions(db, oldVersion)
        upgradeModernVersions(db, oldVersion)
    }

    private fun upgradeLegacyVersions(db: SQLiteDatabase, oldVersion: Int) {
        if (oldVersion < V4) {
            Log.i(TAG, "upgrading to DB version 4")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.COMMUTE, "int", "0")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.TRAINER, "int", "0")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.ASCENDING, "int", "0")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.DESCENDING, "int", "0")
            db.execSQL(WorkoutSummariesDbHelper.CREATE_TABLE_EXTREMA_VALUES)
            db.execSQL(WorkoutSummariesDbHelper.CREATE_TABLE_ACCUMULATED_SENSORS)
        }
        if (oldVersion < V5) {
            Log.i(TAG, "upgrading to DB version 5")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.EXTREMA_VALUES_CALCULATED, "int", "0")
        }
        if (oldVersion < V10 && doesTableExist(db, "WorkoutNamePatterns")) {
            addColumnIfNotExists(db, "WorkoutNamePatterns", "counter", "int", "0")
        }
        if (oldVersion < V11) {
            upgradeToVersion11(db)
        }
        if (oldVersion < V13) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.MAP_POLYLINE, "text", "''")
        }
        if (oldVersion < V14) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.DISTANCE_STREAM, "text", "''")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.ALTITUDE_STREAM, "text", "''")
        }
        if (oldVersion < V16) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.UPLOAD_TO_STRAVA, "int", "-1")
        }
        if (oldVersion < V17) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.DISTANCE_STREAM, "text", "''")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.ALTITUDE_STREAM, "text", "''")
        }
    }

    private fun upgradeToVersion11(db: SQLiteDatabase) {
        Log.i(TAG, "upgrading to DB version 11")
        addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.SPORT_ID, "int", "0")
        addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.B_SPORT, "text", null)
        if (SqliteSchemaUtils.hasColumn(db, WorkoutSummaries.TABLE, "sport")) {
            backfillV11WorkoutSummarySports(db)
        }
        if (doesTableExist(db, "WorkoutNamePatterns")) {
            addColumnIfNotExists(db, "WorkoutNamePatterns", "sportId", "text", "'???'")
            if (SqliteSchemaUtils.hasColumn(db, "WorkoutNamePatterns", "sport")) {
                backfillV11WorkoutNamePatternSports(db)
            }
        }
    }

    private fun backfillV11WorkoutSummarySports(db: SQLiteDatabase) {
        val contentValues = ContentValues()
        db.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.C_ID, "sport"),
            null, null, null, null, null
        ).use { cursor ->
            val idCol = cursor.getColumnIndex(WorkoutSummaries.C_ID)
            val sportCol = cursor.getColumnIndex("sport")
            while (cursor.moveToNext()) {
                contentValues.clear()
                val id = if (idCol != -1) cursor.getLong(idCol) else -1L
                val sport = if (sportCol != -1) cursor.getString(sportCol) else ""
                contentValues.put(
                    WorkoutSummaries.SPORT_ID,
                    SportTypeDatabaseManager.getSportTypeIdFromTTSportTypeName(sport)
                )
                contentValues.put(
                    WorkoutSummaries.B_SPORT,
                    SportTypeDatabaseManager.getBSportType(sport).name
                )
                db.update(
                    WorkoutSummaries.TABLE,
                    contentValues,
                    "${WorkoutSummaries.C_ID}=?",
                    arrayOf(id.toString())
                )
            }
        }
    }

    private fun backfillV11WorkoutNamePatternSports(db: SQLiteDatabase) {
        val contentValues = ContentValues()
        db.query(
            "WorkoutNamePatterns",
            arrayOf(WorkoutSummaries.C_ID, "sport"),
            null, null, null, null, null
        ).use { cursor ->
            val idCol = cursor.getColumnIndex(WorkoutSummaries.C_ID)
            val sportCol = cursor.getColumnIndex("sport")
            while (cursor.moveToNext()) {
                contentValues.clear()
                val id = if (idCol != -1) cursor.getLong(idCol) else -1L
                val sport = if (sportCol != -1) cursor.getString(sportCol) else ""
                contentValues.put(
                    "sportId",
                    SportTypeDatabaseManager.getSportTypeIdFromTTSportTypeName(sport).toString()
                )
                db.update(
                    "WorkoutNamePatterns",
                    contentValues,
                    "${WorkoutSummaries.C_ID}=?",
                    arrayOf(id.toString())
                )
            }
        }
    }

    private fun upgradeSpatialAndMetadataVersions(db: SQLiteDatabase, oldVersion: Int) {
        if (oldVersion < V19) {
            Log.i(TAG, "upgrading to DB version 19")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.LATITUDE, "real", null)
            addColumnIfNotExists(db, WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.LONGITUDE, "real", null)
        }
        if (oldVersion < V20) {
            Log.i(TAG, "upgrading to DB version 20")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.CLUSTER_ID, "int", "-1")
        }
        if (oldVersion < V21) {
            Log.i(TAG, "upgrading to DB version 21 (Adding spatial bounds)")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.BOUND_MIN_LAT, "real", null)
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.BOUND_MIN_LNG, "real", null)
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.BOUND_MAX_LAT, "real", null)
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.BOUND_MAX_LNG, "real", null)
        }
        if (oldVersion < V22) {
            Log.i(TAG, "upgrading to DB version 22 (Adding composite index on extrema table for start locations)")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_extrema_sensor_extrema ON ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                    "(${WorkoutSummaries.SENSOR_TYPE}, ${WorkoutSummaries.EXTREMA_TYPE})"
            )
        }
        if (oldVersion < V23) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.RACE, "int", "0")
        }
        if (oldVersion < V24) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.SOURCE, "text", "'TRACKED'")
        }
        if (oldVersion < V25) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.COUNT, "int", null)
        }
        if (oldVersion < V26) {
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_extrema_workout_sensor_extrema ON " +
                    "${WorkoutSummaries.TABLE_EXTREMA_VALUES} (${WorkoutSummaries.WORKOUT_ID}, " +
                    "${WorkoutSummaries.SENSOR_TYPE}, ${WorkoutSummaries.EXTREMA_TYPE})"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_summaries_cluster_id ON " +
                    "${WorkoutSummaries.TABLE} (${WorkoutSummaries.CLUSTER_ID})"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_summaries_file_base_name_nocase ON " +
                    "${WorkoutSummaries.TABLE} (${WorkoutSummaries.FILE_BASE_NAME} COLLATE NOCASE)"
            )
        }
        if (oldVersion < V27) {
            db.execSQL(WorkoutSummariesDbHelper.CREATE_TABLE_WORKOUT_PHOTOS)
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_workout_photos_workout_id ON " +
                    "${WorkoutSummaries.TABLE_WORKOUT_PHOTOS} (${WorkoutSummaries.WORKOUT_ID})"
            )
        }
    }

    private fun upgradeModernVersions(db: SQLiteDatabase, oldVersion: Int) {
        if (oldVersion < V28) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.RECORDING_ERRORS, "text", null)
        }
        if (oldVersion < V29) {
            db.execSQL(WorkoutSummariesDbHelper.CREATE_TABLE_CARDIO_POWER_DYNAMICS)
        }
        if (oldVersion < V30) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.RPE, "int", null)
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.FEEL, "int", null)
        }
        if (oldVersion < V31) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_DEVICE_ID, "text", null)
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_EXERCISE_ID, "text", null)
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_EXPECTED_START_MS, "int", "0")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_EXPECTED_END_MS, "int", "0")
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_SYNC_PENDING, "int", "0")
        }
        if (oldVersion < V32) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.EPIC, "int", "0")
        }
        if (oldVersion < V33) {
            db.execSQL(RaceResultsSchema.CREATE_TABLE_SQL)
            db.execSQL(RaceResultsSchema.CREATE_INDEX_RACE_DATE_SQL)
        }
        if (oldVersion < V34) {
            addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.EXCLUDE_FROM_PRS, "int", "0")
        }
        if (oldVersion < V35) {
            db.execSQL(WorkoutPauseSchema.CREATE_TABLE_SQL)
            db.execSQL(WorkoutPauseSchema.CREATE_INDEX_WORKOUT_START_SQL)
        }
        if (oldVersion < V36) {
            addColumnIfNotExists(db, RaceResultsSchema.TABLE, RaceResultsSchema.NOTES, "TEXT", null)
        }
        if (oldVersion < V37) RaceResultsSchema.migrateToV37(db)
        if (oldVersion < V38) WorkoutSummariesSchemaAndAltitudeHelper.migrateToV38(db)
        if (oldVersion < V39) WorkoutSummariesSchemaAndAltitudeHelper.migrateToV39(db)
    }

    @JvmStatic
    fun addColumnIfNotExists(
        db: SQLiteDatabase,
        table: String,
        column: String,
        type: String,
        defaultValue: String?
    ) {
        if (!SqliteSchemaUtils.hasColumn(db, table, column)) {
            val sql = if (defaultValue != null) {
                "ALTER TABLE $table ADD COLUMN $column $type DEFAULT $defaultValue;"
            } else {
                "ALTER TABLE $table ADD COLUMN $column $type;"
            }
            db.execSQL(sql)
        }
    }

    private fun doesTableExist(db: SQLiteDatabase, tableName: String): Boolean {
        return try {
            db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(tableName)
            ).use { cursor -> cursor.moveToFirst() }
        } catch (_: RuntimeException) {
            false
        }
    }

    @JvmStatic
    fun migrateSpatialBoundsStatic(db: SQLiteDatabase) {
        Log.i(TAG, "Populating spatial bounds for existing workouts...")
        val selection = "${WorkoutSummaries.BOUND_MIN_LAT} IS NULL AND " +
            "${WorkoutSummaries.MAP_POLYLINE} IS NOT NULL AND ${WorkoutSummaries.MAP_POLYLINE} != ''"
        val pending = ArrayList<Pair<Long, StreamSummaryCalculator.GeoBounds>>()
        db.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.C_ID, WorkoutSummaries.MAP_POLYLINE),
            selection, null, null, null, null
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID)
            val polylineIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.MAP_POLYLINE)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val bounds = StreamSummaryCalculator.computeBoundsFromPolyline(cursor.getString(polylineIdx))
                if (bounds != null) {
                    pending.add(id to bounds)
                }
            }
        }
        if (pending.isEmpty()) return
        db.beginTransaction()
        try {
            val cv = ContentValues()
            for ((id, bounds) in pending) {
                cv.clear()
                cv.put(WorkoutSummaries.BOUND_MIN_LAT, bounds.minLat)
                cv.put(WorkoutSummaries.BOUND_MIN_LNG, bounds.minLng)
                cv.put(WorkoutSummaries.BOUND_MAX_LAT, bounds.maxLat)
                cv.put(WorkoutSummaries.BOUND_MAX_LNG, bounds.maxLng)
                db.update(WorkoutSummaries.TABLE, cv, "${WorkoutSummaries.C_ID}=?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @JvmStatic
    fun migrateExtremaPositions(context: Context, summariesDb: SQLiteDatabase) {
        Log.i(TAG, "Starting migration of extrema positions...")
        val summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesManager = WorkoutSamplesDatabaseManager.getInstance(context)
        val pending = collectMissingPositionExtrema(summariesDb)
        if (pending.isEmpty()) return
        val resolved = pending.mapNotNull { (workoutId, item) ->
            val legacyPos = samplesManager.getExtremaPosition(
                summariesDb, summariesManager, workoutId, item.sensorType, item.extremaType
            )
            legacyPos?.latLng?.let { latLng ->
                workoutId to ExtremaUpdateRecord(item.sensorType, item.extremaType, item.value, latLng)
            }
        }
        if (resolved.isEmpty()) return
        summariesDb.beginTransaction()
        try {
            for ((workoutId, r) in resolved) {
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, r.sensorType, r.extremaType, r.value, r.position
                )
            }
            summariesDb.setTransactionSuccessful()
        } finally {
            summariesDb.endTransaction()
        }
    }

    private fun collectMissingPositionExtrema(
        summariesDb: SQLiteDatabase
    ): List<Pair<Long, ExtremaUpdateRecord>> {
        val selection = "${WorkoutSummaries.LATITUDE} IS NULL AND ${WorkoutSummaries.EXTREMA_TYPE} != ?"
        val columns = arrayOf(
            WorkoutSummaries.WORKOUT_ID,
            WorkoutSummaries.SENSOR_TYPE,
            WorkoutSummaries.EXTREMA_TYPE,
            WorkoutSummaries.VALUE
        )
        val pending = ArrayList<Pair<Long, ExtremaUpdateRecord>>()
        summariesDb.query(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            columns, selection, arrayOf(ExtremaType.AVG.name), null, null, null
        ).use { cursor ->
            val workoutIdIdx = cursor.getColumnIndex(WorkoutSummaries.WORKOUT_ID)
            val sensorTypeIdx = cursor.getColumnIndex(WorkoutSummaries.SENSOR_TYPE)
            val extremaTypeIdx = cursor.getColumnIndex(WorkoutSummaries.EXTREMA_TYPE)
            val valueIdx = cursor.getColumnIndex(WorkoutSummaries.VALUE)
            while (cursor.moveToNext()) {
                val sensorTypeName = cursor.getString(sensorTypeIdx)
                val extremaTypeName = cursor.getString(extremaTypeIdx)
                val sensorType = EnumUtils.safeValueOfOrNull(SensorType::class.java, sensorTypeName, TAG)
                val extremaType = EnumUtils.safeValueOfOrNull(ExtremaType::class.java, extremaTypeName, TAG)
                if (sensorType == null || extremaType == null) {
                    Log.w(
                        TAG,
                        "Skipping legacy position migration for unrecognized enum: $sensorTypeName $extremaTypeName"
                    )
                    continue
                }
                pending.add(
                    cursor.getLong(workoutIdIdx) to
                        ExtremaUpdateRecord(sensorType, extremaType, cursor.getDouble(valueIdx), null)
                )
            }
        }
        return pending
    }

    @JvmStatic
    fun migrateExistingWorkouts(context: Context, db: SQLiteDatabase, forceRecalc: Boolean) {
        Log.i(TAG, "Starting combined migration (forceRecalc=$forceRecalc)...")
        val selection = if (forceRecalc) {
            null
        } else {
            "(${WorkoutSummaries.MAP_POLYLINE} = '' OR " +
                "${WorkoutSummaries.DISTANCE_STREAM} = '' OR " +
                "${WorkoutSummaries.ALTITUDE_STREAM} = '')"
        }
        val workouts = ArrayList<Pair<Long, String>>()
        db.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.C_ID, WorkoutSummaries.FILE_BASE_NAME),
            selection, null, null, null, null
        ).use { cursor ->
            val idIdx = cursor.getColumnIndex(WorkoutSummaries.C_ID)
            val fileIdx = cursor.getColumnIndex(WorkoutSummaries.FILE_BASE_NAME)
            while (cursor.moveToNext()) {
                val fileName = cursor.getString(fileIdx)
                if (fileName != null) {
                    workouts.add(cursor.getLong(idIdx) to fileName)
                }
            }
        }
        for ((workoutId, fileName) in workouts) {
            migrateOneWorkout(context, db, workoutId, fileName)
        }
    }

    @JvmStatic
    fun migrateOneWorkout(context: Context, db: SQLiteDatabase, workoutId: Long, baseFileName: String) {
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val tableExists = samplesDb.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(baseFileName)
        ).use { it.moveToFirst() }
        if (!tableExists) return

        val latLngs = ArrayList<LatLng>()
        val altitudes = ArrayList<Double>()
        val distances = ArrayList<Double>()
        readSubsampledStreams(samplesDb, tableName, latLngs, altitudes, distances)

        val values = ContentValues()
        StreamSummaryCalculator.encodePolyline(latLngs)?.let { values.put(WorkoutSummaries.MAP_POLYLINE, it) }
        if (altitudes.isNotEmpty()) {
            values.put(WorkoutSummaries.ALTITUDE_STREAM, StreamSummaryCalculator.encodeDoubleStreamOrEmpty(altitudes))
        }
        if (distances.isNotEmpty()) {
            values.put(WorkoutSummaries.DISTANCE_STREAM, StreamSummaryCalculator.encodeDoubleStreamOrEmpty(distances))
        }
        if (values.size() > 0) {
            db.beginTransaction()
            try {
                db.update(WorkoutSummaries.TABLE, values, "${WorkoutSummaries.C_ID}=?", arrayOf(workoutId.toString()))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private data class StreamColumnIndices(
        val latIdx: Int,
        val lonIdx: Int,
        val altIdx: Int,
        val distIdx: Int
    )

    private fun readSubsampledStreams(
        samplesDb: SQLiteDatabase,
        tableName: String,
        latLngs: MutableList<LatLng>,
        altitudes: MutableList<Double>,
        distances: MutableList<Double>
    ) {
        samplesDb.query(tableName, null, null, null, null, null, null).use { cursor ->
            val cols = StreamColumnIndices(
                latIdx = cursor.getColumnIndex("LATITUDE"),
                lonIdx = cursor.getColumnIndex("LONGITUDE"),
                altIdx = cursor.getColumnIndex("ALTITUDE"),
                distIdx = cursor.getColumnIndex("DISTANCE_m")
            )
            if (!cursor.moveToFirst()) return
            do {
                appendSubsampledRow(cursor, cols, latLngs, altitudes, distances)
            } while (cursor.move(WorkoutSummaries.ENCODING_STEP_SIZE))
        }
    }

    private fun appendSubsampledRow(
        cursor: android.database.Cursor,
        cols: StreamColumnIndices,
        latLngs: MutableList<LatLng>,
        altitudes: MutableList<Double>,
        distances: MutableList<Double>
    ) {
        val lat = cursor.readFiniteDoubleOrNull(cols.latIdx)
        val lon = cursor.readFiniteDoubleOrNull(cols.lonIdx)
        if (lat != null && lon != null) {
            latLngs.add(LatLng(lat, lon))
        }
        val dist = cursor.readFiniteDoubleOrNull(cols.distIdx)
        if (cols.altIdx != -1 && cols.distIdx != -1) {
            val alt = cursor.readFiniteDoubleOrNull(cols.altIdx)
            if (alt != null && dist != null) {
                altitudes.add(alt)
                distances.add(dist)
            }
        } else if (dist != null) {
            distances.add(dist)
        }
    }

    private fun android.database.Cursor.readFiniteDoubleOrNull(idx: Int): Double? {
        if (idx == -1 || isNull(idx)) return null
        return getDouble(idx).takeIf { it.isFinite() }
    }
}
