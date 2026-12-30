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
import android.database.Cursor
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import java.io.File
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Extracted workout-photos and cardio-power-dynamics SQLite query collaborator for
 * [WorkoutSummariesDatabaseManager] (`REQ-DAT-055.5`, `ATT-10139`).
 */
internal object WorkoutSummariesMapStreamQueries {

    private const val TAG = "WorkoutSummariesMedia"

    private val PHOTO_COLUMNS = arrayOf(
        WorkoutSummaries.C_ID,
        WorkoutSummaries.WORKOUT_ID,
        WorkoutSummaries.PHOTO_FILE_PATH,
        WorkoutSummaries.PHOTO_TAKEN_AT_MS,
        WorkoutSummaries.PHOTO_LATITUDE,
        WorkoutSummaries.PHOTO_LONGITUDE,
        WorkoutSummaries.PHOTO_CAPTION
    )

    @JvmStatic
    @Suppress("LongParameterList")
    fun insertPhoto(
        db: SQLiteDatabase,
        workoutId: Long,
        filePath: String,
        takenAtMs: Long?,
        latitude: Double?,
        longitude: Double?,
        caption: String?
    ): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId)
            put(WorkoutSummaries.PHOTO_FILE_PATH, filePath)
            putNullableLong(WorkoutSummaries.PHOTO_TAKEN_AT_MS, takenAtMs)
            putNullableDouble(WorkoutSummaries.PHOTO_LATITUDE, latitude)
            putNullableDouble(WorkoutSummaries.PHOTO_LONGITUDE, longitude)
            putNullableString(WorkoutSummaries.PHOTO_CAPTION, caption)
        }
        return db.insert(WorkoutSummaries.TABLE_WORKOUT_PHOTOS, null, cv)
    }

    @JvmStatic
    fun getPhotosForWorkout(db: SQLiteDatabase, workoutId: Long): List<WorkoutPhotoEntry> {
        val photos = ArrayList<WorkoutPhotoEntry>()
        try {
            db.query(
                WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
                PHOTO_COLUMNS,
                "${WorkoutSummaries.WORKOUT_ID}=?",
                arrayOf(workoutId.toString()),
                null, null, "${WorkoutSummaries.C_ID} ASC"
            ).use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID)
                val wIdCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_ID)
                val fileCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_FILE_PATH)
                val timeCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_TAKEN_AT_MS)
                val latCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_LATITUDE)
                val lngCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_LONGITUDE)
                val capCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_CAPTION)
                while (cursor.moveToNext()) {
                    photos.add(
                        WorkoutPhotoEntry(
                            id = cursor.getLong(idCol),
                            workoutId = cursor.getLong(wIdCol),
                            filePath = cursor.getString(fileCol),
                            takenAtMs = if (cursor.isNull(timeCol)) null else cursor.getLong(timeCol),
                            latitude = if (cursor.isNull(latCol)) null else cursor.getDouble(latCol),
                            longitude = if (cursor.isNull(lngCol)) null else cursor.getDouble(lngCol),
                            caption = if (cursor.isNull(capCol)) null else cursor.getString(capCol)
                        )
                    )
                }
            }
        } catch (e: SQLException) {
            Log.e(TAG, "Error fetching photos for workout $workoutId", e)
        }
        return photos
    }

    @JvmStatic
    fun updatePhotoCoordinates(
        db: SQLiteDatabase,
        photoId: Long,
        latitude: Double?,
        longitude: Double?
    ): Boolean {
        val cv = ContentValues().apply {
            putNullableDouble(WorkoutSummaries.PHOTO_LATITUDE, latitude)
            putNullableDouble(WorkoutSummaries.PHOTO_LONGITUDE, longitude)
        }
        val rows = db.update(
            WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
            cv,
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(photoId.toString())
        )
        return rows > 0
    }

    @JvmStatic
    fun deletePhoto(db: SQLiteDatabase, photoId: Long): Boolean {
        var filePath: String? = null
        try {
            db.query(
                WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
                arrayOf(WorkoutSummaries.PHOTO_FILE_PATH),
                "${WorkoutSummaries.C_ID}=?",
                arrayOf(photoId.toString()),
                null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    filePath = cursor.getString(0)
                }
            }
        } catch (e: SQLException) {
            Log.e(TAG, "Error querying photo file path before deletion: $photoId", e)
        }
        val deleted = db.delete(
            WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(photoId.toString())
        )
        val pathToDelete = filePath
        if (pathToDelete != null) {
            try {
                val file = File(pathToDelete)
                if (file.exists()) file.delete()
            } catch (e: SecurityException) {
                Log.w(TAG, "Could not delete physical photo file: $pathToDelete", e)
            }
        }
        return deleted > 0
    }

    @JvmStatic
    fun saveCardioPowerDynamics(db: SQLiteDatabase, workoutId: Long, record: CardioPowerDynamicsRecord) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.CPD_WORKOUT_ID, workoutId)
            put(WorkoutSummaries.CPD_TAU_START, record.tauStart)
            put(WorkoutSummaries.CPD_HR0_START, record.hr0Start)
            put(WorkoutSummaries.CPD_K_START, record.kStart)
            put(WorkoutSummaries.CPD_HR200_START, record.hr200Start)
            put(WorkoutSummaries.CPD_R2_START, record.r2Start)
            put(WorkoutSummaries.CPD_RMSE_START, record.rmseStart)
            putNullableDouble(WorkoutSummaries.CPD_TAU_END, record.tauEnd)
            putNullableDouble(WorkoutSummaries.CPD_HR0_END, record.hr0End)
            putNullableDouble(WorkoutSummaries.CPD_K_END, record.kEnd)
            putNullableDouble(WorkoutSummaries.CPD_HR200_END, record.hr200End)
            putNullableDouble(WorkoutSummaries.CPD_R2_END, record.r2End)
            putNullableDouble(WorkoutSummaries.CPD_RMSE_END, record.rmseEnd)
            putNullableDouble(WorkoutSummaries.CPD_DELTA_HR200, record.deltaHr200)
            putNullableDouble(WorkoutSummaries.CPD_DELTA_TAU, record.deltaTau)
            putNullableDouble(WorkoutSummaries.CPD_DELTA_HR0, record.deltaHr0)
        }
        val updated = db.update(
            WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS,
            cv,
            "${WorkoutSummaries.CPD_WORKOUT_ID}=?",
            arrayOf(workoutId.toString())
        )
        if (updated == 0) {
            db.insertWithOnConflict(
                WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS,
                null, cv, SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    @JvmStatic
    fun getCardioPowerDynamics(db: SQLiteDatabase, workoutId: Long): CardioPowerDynamicsRecord? {
        return try {
            db.query(
                WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS,
                null,
                "${WorkoutSummaries.CPD_WORKOUT_ID}=?",
                arrayOf(workoutId.toString()),
                null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) parseCardioPowerDynamicsRecord(cursor, workoutId) else null
            }
        } catch (e: SQLException) {
            Log.e(TAG, "Error querying cardio_power_dynamics for workout $workoutId", e)
            null
        }
    }

    @JvmStatic
    fun getCardioPowerDynamicsForWorkouts(
        db: SQLiteDatabase,
        workoutIds: Collection<Long>
    ): Map<Long, CardioPowerDynamicsRecord> {
        val result = HashMap<Long, CardioPowerDynamicsRecord>()
        if (workoutIds.isEmpty()) return result
        for (chunkArgs in SqliteSchemaUtils.chunkLongIdsAsStrings(workoutIds)) {
            appendCardioPowerChunk(db, chunkArgs, result)
        }
        return result
    }

    private fun appendCardioPowerChunk(
        db: SQLiteDatabase,
        chunkArgs: Array<String>,
        result: MutableMap<Long, CardioPowerDynamicsRecord>
    ) {
        val selection = "${WorkoutSummaries.CPD_WORKOUT_ID} IN (" +
            "${SqliteSchemaUtils.buildInPlaceholders(chunkArgs.size)})"
        try {
            db.query(
                WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS,
                null, selection, chunkArgs, null, null, null
            ).use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_WORKOUT_ID)
                while (cursor.moveToNext()) {
                    val workoutId = cursor.getLong(idCol)
                    result[workoutId] = parseCardioPowerDynamicsRecord(cursor, workoutId)
                }
            }
        } catch (e: SQLException) {
            Log.e(TAG, "Error querying batch cardio_power_dynamics", e)
        }
    }

    @JvmStatic
    fun getCardioPowerDynamicsFitnessTrendSamples(
        db: SQLiteDatabase?,
        minR2: Double
    ): List<CardioPowerTrendSample> {
        val samples = ArrayList<CardioPowerTrendSample>()
        if (db == null || !db.isOpen) return samples

        val sql = "SELECT w.${WorkoutSummaries.C_ID} AS workout_id, " +
            "w.${WorkoutSummaries.TIME_START} AS time_start_str, cpd.* " +
            "FROM ${WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS} cpd " +
            "INNER JOIN ${WorkoutSummaries.TABLE} w ON w.${WorkoutSummaries.C_ID} = " +
            "cpd.${WorkoutSummaries.CPD_WORKOUT_ID} " +
            "WHERE cpd.${WorkoutSummaries.CPD_R2_START} >= ? " +
            "ORDER BY w.${WorkoutSummaries.TIME_START} ASC"

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        try {
            db.rawQuery(sql, arrayOf(minR2.toString())).use { cursor ->
                while (cursor.moveToNext()) {
                    val workoutId = cursor.getLong(cursor.getColumnIndexOrThrow("workout_id"))
                    val timeStartStr = cursor.getString(cursor.getColumnIndexOrThrow("time_start_str"))
                    val startMs = parseUtcTimestamp(sdf, timeStartStr)
                    val record = parseCardioPowerDynamicsRecord(cursor, workoutId)
                    samples.add(CardioPowerTrendSample(workoutId, startMs, record))
                }
            }
        } catch (e: SQLException) {
            Log.e(TAG, "Error querying cardio power dynamics fitness trend samples", e)
        }
        return samples
    }

    private fun parseUtcTimestamp(sdf: SimpleDateFormat, timeStartStr: String?): Long {
        if (timeStartStr.isNullOrBlank()) return 0L
        return try {
            sdf.parse(timeStartStr)?.time ?: 0L
        } catch (e: ParseException) {
            Log.e(TAG, "Error parsing time_start: $timeStartStr", e)
            0L
        }
    }

    private fun parseCardioPowerDynamicsRecord(cursor: Cursor, workoutId: Long): CardioPowerDynamicsRecord =
        CardioPowerDynamicsRecord(
            workoutId = workoutId,
            tauStart = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_TAU_START)),
            hr0Start = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_HR0_START)),
            kStart = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_K_START)),
            hr200Start = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_HR200_START)),
            r2Start = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_R2_START)),
            rmseStart = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_RMSE_START)),
            tauEnd = cursor.getNullableDouble(WorkoutSummaries.CPD_TAU_END),
            hr0End = cursor.getNullableDouble(WorkoutSummaries.CPD_HR0_END),
            kEnd = cursor.getNullableDouble(WorkoutSummaries.CPD_K_END),
            hr200End = cursor.getNullableDouble(WorkoutSummaries.CPD_HR200_END),
            r2End = cursor.getNullableDouble(WorkoutSummaries.CPD_R2_END),
            rmseEnd = cursor.getNullableDouble(WorkoutSummaries.CPD_RMSE_END),
            deltaHr200 = cursor.getNullableDouble(WorkoutSummaries.CPD_DELTA_HR200),
            deltaTau = cursor.getNullableDouble(WorkoutSummaries.CPD_DELTA_TAU),
            deltaHr0 = cursor.getNullableDouble(WorkoutSummaries.CPD_DELTA_HR0)
        )

    private fun ContentValues.putNullableDouble(key: String, value: Double?) {
        if (value != null) put(key, value) else putNull(key)
    }

    private fun ContentValues.putNullableLong(key: String, value: Long?) {
        if (value != null) put(key, value) else putNull(key)
    }

    private fun ContentValues.putNullableString(key: String, value: String?) {
        if (value != null) put(key, value) else putNull(key)
    }

    private fun Cursor.getNullableDouble(column: String): Double? {
        val idx = getColumnIndexOrThrow(column)
        return if (isNull(idx)) null else getDouble(idx)
    }
}
