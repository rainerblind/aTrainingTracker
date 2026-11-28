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

import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator

/**
 * Dedicated SQLite query helper for per-workout Mean Maximal Power (MMP) curve benchmarks
 * (`REQ-REV-023.1`, `ATT-9722`).
 *
 * Extracted outside `WorkoutSummariesDatabaseManager.java` to respect its ratcheted LoC ceiling
 * and maintain zero upward `.ui.*` imports in the `database` layer (`REQ-PRO-050.5`).
 */
object WorkoutMmpBenchmarkQueries {

    private const val TAG = "WorkoutMmpBenchmarkQueries"

    /** Rolling form window duration in days (42-day CTL horizon). */
    const val ROLLING_WINDOW_DAYS: Long = 42L

    /** Rolling form window duration in seconds ($42 \times 86{,}400\text{ s}$). */
    const val ROLLING_WINDOW_SECONDS: Long = ROLLING_WINDOW_DAYS * 86_400L

    private val SENSOR_TO_DURATION_SEC: Map<String, Int> = mapOf(
        SensorType.POWER_PEAK_5S.name to 5,
        SensorType.POWER_PEAK_1M.name to 60,
        SensorType.POWER_PEAK_5M.name to 300,
        SensorType.POWER_PEAK_20M.name to 1200
    )

    private const val POWER_PEAK_SENSORS_SQL =
        "'POWER_PEAK_5S', 'POWER_PEAK_1M', 'POWER_PEAK_5M', 'POWER_PEAK_20M'"

    /**
     * Immutable data-layer snapshot containing this workout's MMP peaks and the athlete's
     * historical All-Time and 42-Day PR benchmarks **excluding** [workoutId] so breakthrough
     * deltas are authentic without self-comparison (`REQ-REV-023.1`).
     */
    data class Snapshot(
        val workoutId: Long,
        val sessionPeaks: Map<Int, Double> = emptyMap(),
        val allTimePrExcludingCurrent: Map<Int, Double> = emptyMap(),
        val rolling42DayPrExcludingCurrent: Map<Int, Double> = emptyMap(),
        val densityGrid: MmpDensityGrid? = null
    ) {
        val hasSessionPeaks: Boolean
            get() = sessionPeaks.values.any { it.isFinite() && it > 0.0 && it <= PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS }

        val hasDensityGrid: Boolean
            get() = densityGrid?.isAvailable == true
    }

    /**
     * Loads the complete MMP snapshot for [workoutId] from [summariesDb] with an automatic
     * on-the-fly fallback to [samplesDb] via [PowerPhysiologyCalculator.computeMmpPeakPowers]
     * when `POWER_PEAK_*` rows are not yet persisted in `ExtremumValues`, plus single-pass
     * rolling-window power-duration density computation (`REQ-REV-024.1`).
     */
    @JvmStatic
    @JvmOverloads
    fun loadWorkoutMmpSnapshot(
        summariesDb: SQLiteDatabase?,
        samplesDb: SQLiteDatabase?,
        workoutId: Long,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): Snapshot {
        if (summariesDb == null || !summariesDb.isOpen || workoutId <= 0L) {
            return Snapshot(workoutId = workoutId)
        }

        val persistedPeaks = querySessionPersistedPeaks(summariesDb, workoutId)
        val loadedSamples = loadWorkoutPowerSamples(summariesDb, samplesDb, workoutId)

        val sessionPeaks = if (persistedPeaks.isNotEmpty()) {
            persistedPeaks
        } else if (loadedSamples != null) {
            computePeaksFromLoadedSamples(loadedSamples.powerSamples, loadedSamples.timestampsSec)
        } else {
            emptyMap()
        }

        if (sessionPeaks.isEmpty()) {
            return Snapshot(workoutId = workoutId)
        }

        val densityGrid = if (loadedSamples != null) {
            try {
                MmpDensityCalculator.computeSingleWorkoutDensity(
                    powerSamplesWatts = loadedSamples.powerSamples,
                    timestampsSec = loadedSamples.timestampsSec
                ).takeIf { it.isAvailable }
            } catch (e: Exception) {
                Log.w(TAG, "Failed computing MMP density grid for workout $workoutId", e)
                null
            }
        } else {
            null
        }

        val allTimeExcluding = queryAllTimeBenchmarksExcludingWorkout(summariesDb, workoutId)
        val workoutStartEpochSec = queryWorkoutStartEpochSec(summariesDb, workoutId) ?: nowEpochSec
        val rolling42dExcluding = query42DayBenchmarksExcludingWorkout(
            summariesDb = summariesDb,
            excludedWorkoutId = workoutId,
            windowEndEpochSec = workoutStartEpochSec
        )

        return Snapshot(
            workoutId = workoutId,
            sessionPeaks = sessionPeaks,
            allTimePrExcludingCurrent = allTimeExcluding,
            rolling42DayPrExcludingCurrent = rolling42dExcluding,
            densityGrid = densityGrid
        )
    }

    /**
     * Queries persisted `POWER_PEAK_5S / 1M / 5M / 20M` (`MAX`, `0 < value <= 2500`) rows
     * for [workoutId] from `ExtremumValues`.
     */
    @JvmStatic
    fun querySessionPersistedPeaks(
        summariesDb: SQLiteDatabase,
        workoutId: Long
    ): Map<Int, Double> {
        val maxWatts = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS
        val sql = "SELECT ${WorkoutSummaries.SENSOR_TYPE}, MAX(${WorkoutSummaries.VALUE}) AS max_val " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
            "WHERE ${WorkoutSummaries.WORKOUT_ID} = ? " +
            "AND ${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND ${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND ${WorkoutSummaries.VALUE} > 0 AND ${WorkoutSummaries.VALUE} <= ${maxWatts.toInt()} " +
            "GROUP BY ${WorkoutSummaries.SENSOR_TYPE}"
        return executeBenchmarkQuery(summariesDb, sql, arrayOf(workoutId.toString()), maxWatts)
    }

    /**
     * Queries athlete All-Time PR power benchmarks (`5s`, `1m`, `5m`, `20m`) strictly excluding
     * [excludedWorkoutId] (`REQ-REV-023.1`).
     */
    @JvmStatic
    fun queryAllTimeBenchmarksExcludingWorkout(
        summariesDb: SQLiteDatabase,
        excludedWorkoutId: Long
    ): Map<Int, Double> {
        val maxWatts = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS
        val sql = "SELECT ${WorkoutSummaries.SENSOR_TYPE}, MAX(${WorkoutSummaries.VALUE}) AS max_val " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
            "WHERE ${WorkoutSummaries.WORKOUT_ID} != ? " +
            "AND ${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND ${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND ${WorkoutSummaries.VALUE} > 0 AND ${WorkoutSummaries.VALUE} <= ${maxWatts.toInt()} " +
            "GROUP BY ${WorkoutSummaries.SENSOR_TYPE}"
        return executeBenchmarkQuery(summariesDb, sql, arrayOf(excludedWorkoutId.toString()), maxWatts)
    }

    /**
     * Queries athlete 42-Day rolling PR power benchmarks (`5s`, `1m`, `5m`, `20m`) across workouts
     * with `TIME_START` in `[windowEndEpochSec - 42d, windowEndEpochSec]`, strictly excluding
     * [excludedWorkoutId] (`REQ-REV-023.1`).
     */
    @JvmStatic
    fun query42DayBenchmarksExcludingWorkout(
        summariesDb: SQLiteDatabase,
        excludedWorkoutId: Long,
        windowEndEpochSec: Long
    ): Map<Int, Double> {
        val maxWatts = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS
        val windowStartEpochSec = (windowEndEpochSec - ROLLING_WINDOW_SECONDS).coerceAtLeast(0L)
        val sql = "SELECT e.${WorkoutSummaries.SENSOR_TYPE}, MAX(e.${WorkoutSummaries.VALUE}) AS max_val " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "INNER JOIN ${WorkoutSummaries.TABLE} w ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID} " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} != ? " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND e.${WorkoutSummaries.VALUE} > 0 AND e.${WorkoutSummaries.VALUE} <= ${maxWatts.toInt()} " +
            "AND CAST(strftime('%s', w.${WorkoutSummaries.TIME_START}) AS INTEGER) >= ? " +
            "AND CAST(strftime('%s', w.${WorkoutSummaries.TIME_START}) AS INTEGER) <= ? " +
            "GROUP BY e.${WorkoutSummaries.SENSOR_TYPE}"
        return executeBenchmarkQuery(
            summariesDb,
            sql,
            arrayOf(
                excludedWorkoutId.toString(),
                windowStartEpochSec.toString(),
                windowEndEpochSec.toString()
            ),
            maxWatts
        )
    }

    /**
     * Read-only on-the-fly fallback computing `5s / 1m / 5m / 20m` peaks directly from
     * `WorkoutSamples.db` via [PowerPhysiologyCalculator.computeMmpPeakPowers] when a power
     * workout has not yet been backfilled into `ExtremumValues`.
     */
    @JvmStatic
    fun computeSessionPeaksOnTheFly(
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?,
        workoutId: Long
    ): Map<Int, Double> {
        val loaded = loadWorkoutPowerSamples(summariesDb, samplesDb, workoutId) ?: return emptyMap()
        return computePeaksFromLoadedSamples(loaded.powerSamples, loaded.timestampsSec)
    }

    private class LoadedPowerSamples(
        val powerSamples: List<Double?>,
        val timestampsSec: List<Long?>
    )

    private fun loadWorkoutPowerSamples(
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?,
        workoutId: Long
    ): LoadedPowerSamples? {
        if (samplesDb == null || !samplesDb.isOpen) return null

        val baseFileName = queryBaseFileName(summariesDb, workoutId) ?: return null
        if (!sampleTableExists(samplesDb, baseFileName)) return null

        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        if (!SqliteSchemaUtils.hasColumn(samplesDb, tableName, SensorType.POWER.name)) {
            return null
        }

        // Fast short-circuit for non-power workouts where the POWER column exists but holds no valid watts
        val maxWattsInt = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS.toInt()
        val hasPositivePower = try {
            samplesDb.rawQuery(
                "SELECT 1 FROM $tableName WHERE \"${SensorType.POWER.name}\" > 0 " +
                    "AND \"${SensorType.POWER.name}\" <= $maxWattsInt LIMIT 1",
                null
            ).use { cursor -> cursor.moveToFirst() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed probing power column for $tableName", e)
            return null
        }
        if (!hasPositivePower) return null

        val hasTimeCol = SqliteSchemaUtils.hasColumn(samplesDb, tableName, WorkoutSamplesDbHelper.TIME)
        val powerSamples = ArrayList<Double?>()
        val timestampsSec = if (hasTimeCol) ArrayList<Long?>() else emptyList<Long?>()

        val sql = if (hasTimeCol) {
            "SELECT CAST(strftime('%s', ${WorkoutSamplesDbHelper.TIME}) AS INTEGER), " +
                "\"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        } else {
            "SELECT \"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        }

        try {
            samplesDb.rawQuery(sql, null).use { cursor ->
                while (cursor.moveToNext()) {
                    if (hasTimeCol) {
                        val ts = if (!cursor.isNull(0)) cursor.getLong(0) else null
                        val power = if (!cursor.isNull(1)) cursor.getDouble(1) else null
                        (timestampsSec as ArrayList<Long?>).add(ts)
                        powerSamples.add(power)
                    } else {
                        val power = if (!cursor.isNull(0)) cursor.getDouble(0) else null
                        powerSamples.add(power)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed scanning samples table $tableName for MMP samples", e)
            return null
        }

        if (powerSamples.size < MmpDensityCalculator.MIN_DURATION_SEC) return null
        return LoadedPowerSamples(powerSamples = powerSamples, timestampsSec = timestampsSec)
    }

    private fun computePeaksFromLoadedSamples(
        powerSamples: List<Double?>,
        timestampsSec: List<Long?>
    ): Map<Int, Double> {
        val computed = PowerPhysiologyCalculator.computeMmpPeakPowers(
            powerSamplesWatts = powerSamples,
            timestampsSec = timestampsSec
        )
        if (computed.isEmpty()) return emptyMap()

        val result = LinkedHashMap<Int, Double>(computed.size)
        for ((sensorType, durationSec) in PowerPhysiologyCalculator.MMP_BENCHMARK_WINDOWS) {
            val watts = computed[sensorType]
            if (watts != null && watts.isFinite() && watts > 0.0 && watts <= PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS) {
                result[durationSec] = watts
            }
        }
        return result
    }

    private fun executeBenchmarkQuery(
        db: SQLiteDatabase,
        sql: String,
        selectionArgs: Array<String>,
        maxWatts: Double
    ): Map<Int, Double> {
        val result = LinkedHashMap<Int, Double>(4)
        try {
            db.rawQuery(sql, selectionArgs).use { cursor ->
                val typeIdx = cursor.getColumnIndex(WorkoutSummaries.SENSOR_TYPE)
                val valIdx = cursor.getColumnIndex("max_val")
                if (typeIdx < 0 || valIdx < 0) return result
                while (cursor.moveToNext()) {
                    val sensorTypeName = cursor.getString(typeIdx) ?: continue
                    val durationSec = SENSOR_TO_DURATION_SEC[sensorTypeName] ?: continue
                    if (cursor.isNull(valIdx)) continue
                    val value = cursor.getDouble(valIdx)
                    if (value.isFinite() && value > 0.0 && value <= maxWatts) {
                        result[durationSec] = value
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed executing MMP benchmark query", e)
        }
        return result
    }

    private fun queryWorkoutStartEpochSec(summariesDb: SQLiteDatabase, workoutId: Long): Long? {
        return try {
            summariesDb.rawQuery(
                "SELECT CAST(strftime('%s', ${WorkoutSummaries.TIME_START}) AS INTEGER) " +
                    "FROM ${WorkoutSummaries.TABLE} WHERE ${WorkoutSummaries.C_ID} = ? LIMIT 1",
                arrayOf(workoutId.toString())
            ).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    cursor.getLong(0).takeIf { it > 0L }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed resolving workout start timestamp for $workoutId", e)
            null
        }
    }

    private fun queryBaseFileName(summariesDb: SQLiteDatabase, workoutId: Long): String? {
        return try {
            summariesDb.rawQuery(
                "SELECT ${WorkoutSummaries.FILE_BASE_NAME} FROM ${WorkoutSummaries.TABLE} " +
                    "WHERE ${WorkoutSummaries.C_ID} = ? LIMIT 1",
                arrayOf(workoutId.toString())
            ).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed querying fileBaseName for $workoutId", e)
            null
        }
    }

    private fun sampleTableExists(samplesDb: SQLiteDatabase, baseFileName: String): Boolean {
        return try {
            samplesDb.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
                arrayOf(baseFileName)
            ).use { cursor -> cursor.moveToFirst() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed checking sample table existence for $baseFileName", e)
            false
        }
    }
}
