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
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierClassifier
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import java.util.Collections
import java.util.WeakHashMap

/**
 * Strictly DB-only SQLite persistence and personal-baseline EF queries for workout-level
 * power outlier classification and user-override state (`REQ-DAT-053.6`, `REQ-DAT-053.7`, `ATT-10641`).
 *
 * Zero `.ui.*` or Compose imports (`REQ-PRO-050.5`).
 */
object WorkoutPowerOutlierQueries {

    private const val TAG = "WorkoutPowerOutlierQ"
    private const val COL_SUMMARY_AVG_HR = 1
    private const val COL_SUMMARY_NP = 2
    private const val COL_SUMMARY_AVG_POWER = 3
    private const val COL_SUMMARY_EF = 4
    private const val COL_HIST_AVG_HR = 0
    private const val COL_HIST_NP = 1
    private const val COL_HIST_AVG_POWER = 2
    private const val COL_HIST_EF = 3

    private data class CachedWorkoutSummariesSchema(
        val dbVersion: Int,
        val columnNames: Set<String>
    )

    private val schemaCacheLock = Any()
    private val workoutSummariesSchemaCache = WeakHashMap<SQLiteDatabase, CachedWorkoutSummariesSchema>()

    @JvmStatic
    @VisibleForTesting
    fun clearSchemaCacheForTesting() {
        synchronized(schemaCacheLock) {
            workoutSummariesSchemaCache.clear()
        }
    }

    private fun safeDbVersion(db: SQLiteDatabase): Int = try {
        db.version
    } catch (_: RuntimeException) {
        -1
    }

    private fun isDbOpenOrUnknown(db: SQLiteDatabase): Boolean = try {
        db.isOpen
    } catch (_: RuntimeException) {
        true
    }

    /**
     * Returns the cached case-insensitive column-name set for `WorkoutSummaries` on [summariesDb]
     * (`PRAGMA table_info(WorkoutSummaries)`), shared across `WorkoutMmpBenchmarkQueries`,
     * `WorkoutPowerOutlierQueries`, `PowerOutlierBackfillHelper`, and `AthleteMmpBenchmarkQueries`
     * (`REQ-STB-046.3.1`, `ATT-10745`).
     */
    @JvmStatic
    fun getWorkoutSummariesColumnNames(summariesDb: SQLiteDatabase): Set<String> {
        var result: Set<String> = emptySet()
        if (!isDbOpenOrUnknown(summariesDb)) {
            synchronized(schemaCacheLock) {
                workoutSummariesSchemaCache.remove(summariesDb)
            }
        } else {
            val version = safeDbVersion(summariesDb)
            val cachedCols = synchronized(schemaCacheLock) {
                workoutSummariesSchemaCache[summariesDb]
                    ?.takeIf { it.dbVersion == version }
                    ?.columnNames
            }
            result = cachedCols ?: queryAndMaybeCacheWorkoutSummariesColumns(summariesDb, version)
        }
        return result
    }

    private fun queryAndMaybeCacheWorkoutSummariesColumns(
        summariesDb: SQLiteDatabase,
        version: Int
    ): Set<String> {
        val queriedCols = SqliteSchemaUtils.getTableColumnNames(summariesDb, WorkoutSummaries.TABLE)
        val hasKnownCapabilities = queriedCols.contains(WorkoutSummaries.EXCLUDE_FROM_PRS) &&
            queriedCols.contains(WorkoutSummaries.POWER_OUTLIER_STATE)
        // Cache versioned DBs (schema changes bump db.version) and unversioned DBs once all capability columns exist.
        return if (queriedCols.isNotEmpty() && (version > 0 || hasKnownCapabilities)) {
            val immutableCols = Collections.unmodifiableSet(queriedCols)
            synchronized(schemaCacheLock) {
                if (isDbOpenOrUnknown(summariesDb) && safeDbVersion(summariesDb) == version) {
                    workoutSummariesSchemaCache[summariesDb] = CachedWorkoutSummariesSchema(version, immutableCols)
                }
            }
            immutableCols
        } else {
            queriedCols
        }
    }

    /**
     * Returns `true` iff `WorkoutSummaries` on [summariesDb] contains [columnName] (case-insensitively),
     * backed by the shared [getWorkoutSummariesColumnNames] cache (`REQ-STB-046.3.1`, `ATT-10745`).
     */
    @JvmStatic
    fun hasWorkoutSummariesColumn(summariesDb: SQLiteDatabase, columnName: String): Boolean =
        getWorkoutSummariesColumnNames(summariesDb).contains(columnName)

    @JvmStatic
    fun hasPowerOutlierStateColumn(summariesDb: SQLiteDatabase): Boolean =
        hasWorkoutSummariesColumn(summariesDb, WorkoutSummaries.POWER_OUTLIER_STATE)

    /**
     * Reads [PowerOutlierState] for [workoutId], safely defaulting to [PowerOutlierState.NONE]
     * on pre-v39 schemas or missing rows.
     */
    @JvmStatic
    fun queryPowerOutlierState(summariesDb: SQLiteDatabase?, workoutId: Long): PowerOutlierState =
        if (summariesDb == null || !summariesDb.isOpen || workoutId <= 0L) {
            PowerOutlierState.NONE
        } else if (!hasPowerOutlierStateColumn(summariesDb)) {
            PowerOutlierState.NONE
        } else {
            queryPowerOutlierStateUnchecked(summariesDb, workoutId)
        }

    private fun queryPowerOutlierStateUnchecked(
        summariesDb: SQLiteDatabase,
        workoutId: Long
    ): PowerOutlierState = try {
        summariesDb.rawQuery(
            "SELECT COALESCE(${WorkoutSummaries.POWER_OUTLIER_STATE}, 0) " +
                "FROM ${WorkoutSummaries.TABLE} WHERE ${WorkoutSummaries.C_ID} = ? LIMIT 1",
            arrayOf(workoutId.toString())
        ).use { cursor -> readPowerOutlierStateRow(cursor) }
    } catch (e: SQLiteException) {
        Log.w(TAG, "Failed querying powerOutlierState for workout $workoutId", e)
        PowerOutlierState.NONE
    }

    private fun readPowerOutlierStateRow(cursor: Cursor): PowerOutlierState =
        if (cursor.moveToFirst() && !cursor.isNull(0)) {
            PowerOutlierState.fromDbCode(cursor.getInt(0))
        } else {
            PowerOutlierState.NONE
        }

    /**
     * Atomically updates both `excludeFromPrs` and `powerOutlierState` for [workoutId].
     */
    @JvmStatic
    fun setWorkoutExcludedAndOutlierState(
        summariesDb: SQLiteDatabase?,
        workoutId: Long,
        excluded: Boolean,
        state: PowerOutlierState
    ): Int {
        if (summariesDb == null || !summariesDb.isOpen || workoutId <= 0L) return 0
        val hasStateCol = hasPowerOutlierStateColumn(summariesDb)
        return try {
            val cv = ContentValues(2).apply {
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, if (excluded) 1 else 0)
                if (hasStateCol) {
                    put(WorkoutSummaries.POWER_OUTLIER_STATE, state.dbCode)
                }
            }
            summariesDb.update(
                WorkoutSummaries.TABLE,
                cv,
                "${WorkoutSummaries.C_ID} = ?",
                arrayOf(workoutId.toString())
            )
        } catch (e: SQLiteException) {
            Log.w(TAG, "Failed updating excludeFromPrs=$excluded state=$state for workout $workoutId", e)
            0
        }
    }

    /**
     * Race-safely auto-excludes a Tier 1 hard outlier (`excludeFromPrs = 1`, `powerOutlierState = AUTO_EXCLUDED_HARD`)
     * strictly when the workout has NOT been explicitly re-included (`USER_INCLUDED`) and is not already excluded.
     *
     * Returns `true` iff this call transitioned the workout to excluded.
     */
    @JvmStatic
    fun applyAutoHardOutlierExclusionIfNotOverridden(
        summariesDb: SQLiteDatabase?,
        workoutId: Long
    ): Boolean {
        if (summariesDb == null || !summariesDb.isOpen || workoutId <= 0L) return false
        val hasStateCol = hasPowerOutlierStateColumn(summariesDb)
        return try {
            val cv = ContentValues(2).apply {
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, 1)
                if (hasStateCol) {
                    put(WorkoutSummaries.POWER_OUTLIER_STATE, PowerOutlierState.AUTO_EXCLUDED_HARD.dbCode)
                }
            }
            val userIncludedCode = PowerOutlierState.USER_INCLUDED.dbCode
            val whereClause = if (hasStateCol) {
                "${WorkoutSummaries.C_ID} = ? " +
                    "AND COALESCE(${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) = 0 " +
                    "AND COALESCE(${WorkoutSummaries.POWER_OUTLIER_STATE}, 0) != $userIncludedCode"
            } else {
                "${WorkoutSummaries.C_ID} = ? AND COALESCE(${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) = 0"
            }
            summariesDb.update(WorkoutSummaries.TABLE, cv, whereClause, arrayOf(workoutId.toString())) > 0
        } catch (e: SQLiteException) {
            Log.w(TAG, "Failed auto-excluding hard outlier workout $workoutId", e)
            false
        }
    }

    /**
     * Persists explicit user dismissal of the Tier 2 soft anomaly banner (`USER_DISMISSED_SOFT`)
     * while leaving `excludeFromPrs` untouched.
     */
    @JvmStatic
    fun setUserDismissedSoftAnomaly(summariesDb: SQLiteDatabase?, workoutId: Long): Int =
        if (summariesDb == null || !summariesDb.isOpen || workoutId <= 0L) {
            0
        } else if (!hasPowerOutlierStateColumn(summariesDb)) {
            0
        } else {
            updateUserDismissedSoftAnomalyUnchecked(summariesDb, workoutId)
        }

    private fun updateUserDismissedSoftAnomalyUnchecked(
        summariesDb: SQLiteDatabase,
        workoutId: Long
    ): Int = try {
        val cv = ContentValues(1).apply {
            put(WorkoutSummaries.POWER_OUTLIER_STATE, PowerOutlierState.USER_DISMISSED_SOFT.dbCode)
        }
        summariesDb.update(
            WorkoutSummaries.TABLE,
            cv,
            "${WorkoutSummaries.C_ID} = ? AND COALESCE(${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) = 0",
            arrayOf(workoutId.toString())
        )
    } catch (e: SQLiteException) {
        Log.w(TAG, "Failed persisting soft anomaly dismissal for workout $workoutId", e)
        0
    }

    /**
     * Summary power/HR fields for a single workout needed for Tier 2 soft anomaly evaluation.
     */
    data class WorkoutEfSummary(
        val activeDurationSec: Int,
        val avgHrBpm: Double?,
        val normalizedPowerWatts: Double?,
        val avgPowerWatts: Double?,
        val persistedPowerEf: Double?
    )

    /**
     * Loads qualifying duration, average HR, NP/average power, and persisted Power EF for [workoutId].
     */
    @JvmStatic
    fun queryWorkoutEfSummary(summariesDb: SQLiteDatabase, workoutId: Long): WorkoutEfSummary? {
        val sql = buildSingleWorkoutEfSummarySql()
        return try {
            summariesDb.rawQuery(sql, arrayOf(workoutId.toString())).use { cursor ->
                if (!cursor.moveToFirst()) return null
                WorkoutEfSummary(
                    activeDurationSec = if (!cursor.isNull(0)) cursor.getInt(0) else 0,
                    avgHrBpm = readNullableDouble(cursor, COL_SUMMARY_AVG_HR),
                    normalizedPowerWatts = readNullableDouble(cursor, COL_SUMMARY_NP),
                    avgPowerWatts = readNullableDouble(cursor, COL_SUMMARY_AVG_POWER),
                    persistedPowerEf = readNullableDouble(cursor, COL_SUMMARY_EF)
                )
            }
        } catch (e: SQLiteException) {
            Log.w(TAG, "Failed querying WorkoutEfSummary for workout $workoutId", e)
            null
        }
    }

    /**
     * Queries valid historical Efficiency Factors (`0 < ef <= 5.0 W/bpm`) across all OTHER
     * non-excluded qualifying power workouts (`duration >= 600 s`, `avgHr >= 100 bpm`,
     * `COALESCE(excludeFromPrs, 0) = 0`) in a single grouped SQL pass (`REQ-DAT-053.6`).
     */
    @JvmStatic
    fun queryHistoricalQualifyingPowerEfsExcluding(
        summariesDb: SQLiteDatabase,
        excludedWorkoutId: Long
    ): List<Double> {
        val hasExcludeCol = hasWorkoutSummariesColumn(summariesDb, WorkoutSummaries.EXCLUDE_FROM_PRS)
        val sql = buildHistoricalEfsSql(hasExcludeCol)
        val minHr = PowerOutlierClassifier.MIN_QUALIFYING_AVG_HR_BPM
        val maxEf = PowerOutlierClassifier.HARD_CEILING_EF_W_PER_BPM
        return try {
            summariesDb.rawQuery(sql, arrayOf(excludedWorkoutId.toString())).use { cursor ->
                collectHistoricalRowEfs(cursor, minHr, maxEf)
            }
        } catch (e: SQLiteException) {
            Log.w(TAG, "Failed querying historical qualifying power EFs", e)
            emptyList()
        }
    }

    private fun collectHistoricalRowEfs(cursor: Cursor, minHr: Double, maxEf: Double): List<Double> {
        val efs = ArrayList<Double>()
        while (cursor.moveToNext()) {
            resolveHistoricalRowEf(cursor, minHr, maxEf)?.let { efs.add(it) }
        }
        return efs
    }

    private fun resolveHistoricalRowEf(cursor: Cursor, minHr: Double, maxEf: Double): Double? {
        val avgHr = readNullableDouble(cursor, COL_HIST_AVG_HR)
        val validHr = avgHr?.takeIf { it.isFinite() && it >= minHr } ?: return null
        val npVal = readNullableDouble(cursor, COL_HIST_NP)?.takeIf(::isPositiveFinite)
        val avgPwr = readNullableDouble(cursor, COL_HIST_AVG_POWER)?.takeIf(::isPositiveFinite)
        val persistedEf = readNullableDouble(cursor, COL_HIST_EF)?.takeIf(::isPositiveFinite)
        val ef = persistedEf
            ?: (npVal ?: avgPwr)?.let { PowerPhysiologyCalculator.calculateEfficiencyFactorPower(it, validHr) }
        return ef?.takeIf { isPositiveFinite(it) && it <= maxEf }
    }

    private fun buildSingleWorkoutEfSummarySql(): String {
        val st = WorkoutSummaries.SENSOR_TYPE
        val et = WorkoutSummaries.EXTREMA_TYPE
        val v = WorkoutSummaries.VALUE
        val tbl = WorkoutSummaries.TABLE
        val extTbl = WorkoutSummaries.TABLE_EXTREMA_VALUES
        val id = WorkoutSummaries.C_ID
        val wid = WorkoutSummaries.WORKOUT_ID
        val tAct = WorkoutSummaries.TIME_ACTIVE_s
        return "SELECT COALESCE(w.$tAct, 0), " +
            "MAX(CASE WHEN e.$st = '${SensorType.HR.name}' AND e.$et = '${ExtremaType.AVG.name}' " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.NORMALIZED_POWER.name}' " +
            "AND e.$et IN ('${ExtremaType.END.name}', '${ExtremaType.AVG.name}') " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER.name}' AND e.$et = '${ExtremaType.AVG.name}' " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER.name}' " +
            "AND e.$et = '${ExtremaType.EFFICIENCY_FACTOR.name}' " +
            "THEN CAST(e.$v AS REAL) END) " +
            "FROM $tbl w LEFT JOIN $extTbl e ON e.$wid = w.$id " +
            "WHERE w.$id = ? GROUP BY w.$id"
    }

    private fun buildHistoricalEfsSql(hasExcludeCol: Boolean): String {
        val st = WorkoutSummaries.SENSOR_TYPE
        val et = WorkoutSummaries.EXTREMA_TYPE
        val v = WorkoutSummaries.VALUE
        val tbl = WorkoutSummaries.TABLE
        val extTbl = WorkoutSummaries.TABLE_EXTREMA_VALUES
        val id = WorkoutSummaries.C_ID
        val wid = WorkoutSummaries.WORKOUT_ID
        val tAct = WorkoutSummaries.TIME_ACTIVE_s
        val excl = WorkoutSummaries.EXCLUDE_FROM_PRS
        val excludeClause = if (hasExcludeCol) "AND COALESCE(w.$excl, 0) = 0 " else ""
        val minDur = PowerOutlierClassifier.MIN_QUALIFYING_DURATION_SEC
        val sensorsIn = "'${SensorType.HR.name}', '${SensorType.NORMALIZED_POWER.name}', '${SensorType.POWER.name}'"
        return "SELECT " +
            "MAX(CASE WHEN e.$st = '${SensorType.HR.name}' AND e.$et = '${ExtremaType.AVG.name}' " +
            "THEN CAST(e.$v AS REAL) END) AS avg_hr, " +
            "MAX(CASE WHEN e.$st = '${SensorType.NORMALIZED_POWER.name}' " +
            "AND e.$et IN ('${ExtremaType.END.name}', '${ExtremaType.AVG.name}') " +
            "THEN CAST(e.$v AS REAL) END) AS np_val, " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER.name}' AND e.$et = '${ExtremaType.AVG.name}' " +
            "THEN CAST(e.$v AS REAL) END) AS avg_pwr, " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER.name}' " +
            "AND e.$et = '${ExtremaType.EFFICIENCY_FACTOR.name}' " +
            "THEN CAST(e.$v AS REAL) END) AS ef_val " +
            "FROM $tbl w INNER JOIN $extTbl e ON e.$wid = w.$id " +
            "WHERE w.$id != ? AND COALESCE(w.$tAct, 0) >= $minDur " +
            excludeClause +
            "AND e.$st IN ($sensorsIn) GROUP BY w.$id"
    }

    private fun readNullableDouble(cursor: Cursor, index: Int): Double? =
        if (!cursor.isNull(index)) cursor.getDouble(index) else null

    private fun isPositiveFinite(value: Double): Boolean = value.isFinite() && value > 0.0
}
