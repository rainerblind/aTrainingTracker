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
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierClassifier
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import java.util.WeakHashMap

private const val SECONDS_PER_DAY: Long = 86_400L
private const val MILLIS_PER_SECOND: Long = 1000L
private const val WINDOW_42_DAYS: Long = 42L
private const val WINDOW_90_DAYS: Long = 90L
private const val WINDOW_12_MONTHS_DAYS: Long = 365L

/**
 * Configurable rolling time-window for historical MMP Personal Record reference curves
 * (`REQ-DAT-053.4`, `ATT-9817`).
 */
enum class MmpPrReferenceWindow(val rollingDays: Long?) {
    LAST_42_DAYS(WINDOW_42_DAYS),
    LAST_90_DAYS(WINDOW_90_DAYS),
    LAST_12_MONTHS(WINDOW_12_MONTHS_DAYS),
    ALL_TIME(null);

    val rollingSeconds: Long?
        get() = rollingDays?.times(SECONDS_PER_DAY)

    companion object {
        @JvmStatic
        fun fromStoredName(stored: String?): MmpPrReferenceWindow =
            entries.firstOrNull { it.name == stored } ?: ALL_TIME
    }
}

/**
 * Dedicated SQLite query helper for per-workout and live Mean Maximal Power (MMP) curve benchmarks
 * (`REQ-REV-023.1`, `REQ-DAT-053`, `ATT-9722`, `ATT-9817`).
 *
 * Strictly DB-only (`0` `.ui.*` imports per `REQ-PRO-050.5`).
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

    private val DURATION_SEC_TO_SENSOR: Map<Int, SensorType> = mapOf(
        5 to SensorType.POWER_PEAK_5S,
        60 to SensorType.POWER_PEAK_1M,
        300 to SensorType.POWER_PEAK_5M,
        1200 to SensorType.POWER_PEAK_20M
    )

    private const val POWER_PEAK_SENSORS_SQL =
        "'POWER_PEAK_5S', 'POWER_PEAK_1M', 'POWER_PEAK_5M', 'POWER_PEAK_20M'"

    private const val COL_MAX_ALL = "max_all"
    private const val COL_MAX_42D = "max_42d"
    private const val COL_MAX_90D = "max_90d"
    private const val COL_MAX_12M = "max_12m"
    private const val BENCHMARK_MAP_CAPACITY = 4

    private data class CachedExcludeColState(val dbVersion: Int, val hasExcludeCol: Boolean)

    private val excludeColCacheLock = Any()
    private val excludeColCache = WeakHashMap<SQLiteDatabase, CachedExcludeColState>()

    /**
     * Clears the per-DB-instance `excludeFromPrs` schema cache (`REQ-STB-046.3`).
     */
    @JvmStatic
    @VisibleForTesting
    fun clearSchemaCacheForTesting() {
        synchronized(excludeColCacheLock) {
            excludeColCache.clear()
        }
    }

    private fun safeDbVersion(db: SQLiteDatabase): Int = try {
        db.version
    } catch (_: RuntimeException) {
        -1
    }

    private fun hasExcludeFromPrsColumn(summariesDb: SQLiteDatabase): Boolean {
        val version = safeDbVersion(summariesDb)
        synchronized(excludeColCacheLock) {
            val cached = excludeColCache[summariesDb]
            if (cached != null && cached.dbVersion == version) {
                return cached.hasExcludeCol
            }
        }
        val present = SqliteSchemaUtils.hasColumn(
            summariesDb,
            WorkoutSummaries.TABLE,
            WorkoutSummaries.EXCLUDE_FROM_PRS
        )
        // Cache `true` always (SQLite never drops columns on live DBs) and cache `false` when DB is versioned.
        if (present || version > 0) {
            synchronized(excludeColCacheLock) {
                excludeColCache[summariesDb] = CachedExcludeColState(version, present)
            }
        }
        return present
    }

    /**
     * Builds the canonical SQL duration-dependent physiological PR ceiling predicate (`REQ-DAT-053.1`):
     * `5s <= 2,500 W`, `1m <= 1,200 W`, `5m <= 700 W`, `20m <= 600 W`.
     */
    @JvmStatic
    fun buildDurationCeilingSql(sensorTypeCol: String, valueCol: String): String {
        val c5s = PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_5S_WATTS.toInt()
        val c1m = PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_1M_WATTS.toInt()
        val c5m = PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_5M_WATTS.toInt()
        val c20m = PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_20M_WATTS.toInt()
        val numVal = "CAST($valueCol AS REAL)"
        return "($numVal > 0 AND $numVal <= CASE $sensorTypeCol " +
            "WHEN '${SensorType.POWER_PEAK_5S.name}' THEN $c5s " +
            "WHEN '${SensorType.POWER_PEAK_1M.name}' THEN $c1m " +
            "WHEN '${SensorType.POWER_PEAK_5M.name}' THEN $c5m " +
            "WHEN '${SensorType.POWER_PEAK_20M.name}' THEN $c20m " +
            "ELSE 0 END)"
    }

    /**
     * Immutable data-layer snapshot containing this workout's MMP peaks and the athlete's
     * historical All-Time, 42-Day, 90-Day, and 12-Month PR benchmarks **excluding** [workoutId]
     * and workouts marked `excludeFromPrs = 1` (`REQ-REV-023.1`, `REQ-DAT-053`, `ATT-9911`).
     */
    data class Snapshot(
        val workoutId: Long,
        val sessionPeaks: Map<Int, Double> = emptyMap(),
        val allTimePrExcludingCurrent: Map<Int, Double> = emptyMap(),
        val rolling42DayPrExcludingCurrent: Map<Int, Double> = emptyMap(),
        val densityGrid: MmpDensityGrid? = null,
        val rolling90DayPrExcludingCurrent: Map<Int, Double> = emptyMap(),
        val rolling12MonthPrExcludingCurrent: Map<Int, Double> = emptyMap(),
        val isExcludedFromPrs: Boolean = false,
        val healedPersistedPeaks: Boolean = false,
        val powerOutlierState: PowerOutlierState = PowerOutlierState.NONE,
        val isSoftPowerAnomaly: Boolean = false
    ) {
        val hasSessionPeaks: Boolean
            get() = sessionPeaks.values.any { it.isFinite() && it > 0.0 && it <= PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS }

        val hasDensityGrid: Boolean
            get() = densityGrid?.isAvailable == true
    }

    /**
     * Queries the athlete's historical PR power benchmarks (`5s`, `1m`, `5m`, `20m`) across eligible
     * workouts (`COALESCE(w.excludeFromPrs, 0) = 0`) enforcing duration-dependent physiological
     * ceilings and optional rolling [window] (`REQ-DAT-053.1`, `.2`, `.4`).
     */
    @JvmStatic
    @JvmOverloads
    fun queryHistoricalPowerBenchmarks(
        summariesDb: SQLiteDatabase?,
        window: MmpPrReferenceWindow = MmpPrReferenceWindow.ALL_TIME,
        nowEpochSec: Long = System.currentTimeMillis() / MILLIS_PER_SECOND
    ): Map<Int, Double> {
        if (summariesDb == null || !summariesDb.isOpen) return emptyMap()
        val hasExcludeCol = hasExcludeFromPrsColumn(summariesDb)
        val ceilingSql = buildDurationCeilingSql("e.${WorkoutSummaries.SENSOR_TYPE}", "e.${WorkoutSummaries.VALUE}")
        val excludeClause = if (hasExcludeCol) "AND COALESCE(w.${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) = 0 " else ""
        val windowSec = window.rollingSeconds
        val args = ArrayList<String>(1)
        val windowClause = if (windowSec != null) {
            val startSec = (nowEpochSec - windowSec).coerceAtLeast(0L)
            args.add(startSec.toString())
            "AND CAST(strftime('%s', TRIM(w.${WorkoutSummaries.TIME_START})) AS INTEGER) >= ? "
        } else {
            ""
        }
        val sql = "SELECT e.${WorkoutSummaries.SENSOR_TYPE}, " +
            "MAX(CAST(e.${WorkoutSummaries.VALUE} AS REAL)) AS max_val " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "LEFT JOIN ${WorkoutSummaries.TABLE} w ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID} " +
            "WHERE e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND $ceilingSql " +
            excludeClause +
            windowClause +
            "GROUP BY e.${WorkoutSummaries.SENSOR_TYPE}"
        val bindArgs = if (args.isEmpty()) null else args.toTypedArray()
        return executeBenchmarkQuery(summariesDb, sql, bindArgs, enforceDurationCeilings = true)
    }

    /**
     * Persists the per-workout `excludeFromPrs` flag in `WorkoutSummaries` (`REQ-DAT-053.2`).
     * Returns the number of rows updated (`1` on success, `0` if [workoutId] not found or DB closed).
     */
    @JvmStatic
    fun setWorkoutExcludedFromPrs(
        summariesDb: SQLiteDatabase?,
        workoutId: Long,
        excluded: Boolean
    ): Int {
        if (summariesDb == null || !summariesDb.isOpen || workoutId <= 0L) return 0
        return try {
            val cv = ContentValues(1).apply {
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, if (excluded) 1 else 0)
            }
            summariesDb.update(
                WorkoutSummaries.TABLE,
                cv,
                "${WorkoutSummaries.C_ID} = ?",
                arrayOf(workoutId.toString())
            )
        } catch (e: android.database.sqlite.SQLiteException) {
            Log.w(TAG, "Failed updating excludeFromPrs=$excluded for workout $workoutId", e)
            0
        }
    }

    /**
     * Reads whether [workoutId] is flagged as `excludeFromPrs = 1` in `WorkoutSummaries`.
     */
    @JvmStatic
    fun queryWorkoutExcludedFromPrs(summariesDb: SQLiteDatabase, workoutId: Long): Boolean {
        if (!hasExcludeFromPrsColumn(summariesDb)) {
            return false
        }
        return try {
            summariesDb.rawQuery(
                "SELECT COALESCE(${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) FROM ${WorkoutSummaries.TABLE} " +
                    "WHERE ${WorkoutSummaries.C_ID} = ? LIMIT 1",
                arrayOf(workoutId.toString())
            ).use { cursor ->
                cursor.moveToFirst() && !cursor.isNull(0) && cursor.getInt(0) == 1
            }
        } catch (e: android.database.sqlite.SQLiteException) {
            Log.w(TAG, "Failed querying excludeFromPrs for workout $workoutId", e)
            false
        }
    }

    /**
     * Loads the complete MMP snapshot for [workoutId] from [summariesDb] with an automatic
     * on-the-fly fallback to [samplesDb] via [PowerPhysiologyCalculator.computeMmpPeakPowers]
     * when `POWER_PEAK_*` rows are not yet persisted in `ExtremumValues`, plus single-pass
     * rolling-window power-duration density computation (`REQ-REV-024.1`, `REQ-DAT-053`).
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

        val hasExcludeCol = hasExcludeFromPrsColumn(summariesDb)
        val hasOutlierStateCol = WorkoutPowerOutlierQueries.hasPowerOutlierStateColumn(summariesDb)
        val workoutMeta = queryWorkoutSnapshotMetadata(summariesDb, workoutId, hasExcludeCol, hasOutlierStateCol)
        val persistedPeaks = querySessionPersistedPeaks(summariesDb, workoutId)
        val loadedSamples = loadWorkoutPowerSamplesByName(samplesDb, workoutId, workoutMeta.fileBaseName)

        val missingComputedPeaks: Map<Int, Double>
        val sessionPeaks: Map<Int, Double>
        if (loadedSamples != null && persistedPeaks.size < PowerPhysiologyCalculator.MMP_BENCHMARK_WINDOWS.size) {
            val computed = computePeaksFromLoadedSamples(loadedSamples.powerSamples, loadedSamples.timestampsSec)
            val merged = LinkedHashMap<Int, Double>(PowerPhysiologyCalculator.MMP_BENCHMARK_WINDOWS.size)
            merged.putAll(persistedPeaks)
            val missing = LinkedHashMap<Int, Double>()
            for ((durationSec, watts) in computed) {
                if (!merged.containsKey(durationSec)) {
                    merged[durationSec] = watts
                    missing[durationSec] = watts
                }
            }
            sessionPeaks = merged
            missingComputedPeaks = missing
        } else {
            sessionPeaks = persistedPeaks
            missingComputedPeaks = emptyMap()
        }

        // Gate 3 guardrail #1: Preserve excludeFromPrs & powerOutlierState even when sessionPeaks is empty
        // (e.g. 100%-above-2500W corrupted rides) so Tier 1 banner renders while WorkoutMmpCurveCard stays hidden.
        if (sessionPeaks.isEmpty()) {
            return Snapshot(
                workoutId = workoutId,
                isExcludedFromPrs = workoutMeta.isExcludedFromPrs,
                powerOutlierState = workoutMeta.powerOutlierState
            )
        }

        val healedPersistedPeaks = if (missingComputedPeaks.isNotEmpty()) {
            persistMissingSessionPeaksBestEffort(summariesDb, workoutId, missingComputedPeaks)
        } else {
            false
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

        val workoutStartEpochSec = workoutMeta.startEpochSec ?: nowEpochSec
        val benchmarks = queryCombinedBenchmarksExcludingWorkout(
            summariesDb = summariesDb,
            excludedWorkoutId = workoutId,
            windowEndEpochSec = workoutStartEpochSec,
            hasExcludeCol = hasExcludeCol
        )

        val isSoftAnomaly = evaluateSoftPowerAnomalyIfEligible(
            summariesDb = summariesDb,
            workoutId = workoutId,
            workoutMeta = workoutMeta,
            loadedSamples = loadedSamples
        )

        return Snapshot(
            workoutId = workoutId,
            sessionPeaks = sessionPeaks,
            allTimePrExcludingCurrent = benchmarks.allTime,
            rolling42DayPrExcludingCurrent = benchmarks.rolling42d,
            densityGrid = densityGrid,
            rolling90DayPrExcludingCurrent = benchmarks.rolling90d,
            rolling12MonthPrExcludingCurrent = benchmarks.rolling12m,
            isExcludedFromPrs = workoutMeta.isExcludedFromPrs,
            healedPersistedPeaks = healedPersistedPeaks,
            powerOutlierState = workoutMeta.powerOutlierState,
            isSoftPowerAnomaly = isSoftAnomaly
        )
    }

    /**
     * Queries persisted `POWER_PEAK_5S / 1M / 5M / 20M` (`MAX`, `0 < value <= 2500`) rows
     * for [workoutId] from `ExtremumValues`. Keeps values up to `2,500 W` visible on the
     * inspected ride's own card so athletes can identify and exclude corrupted rides.
     */
    @JvmStatic
    fun querySessionPersistedPeaks(
        summariesDb: SQLiteDatabase,
        workoutId: Long
    ): Map<Int, Double> {
        val maxWatts = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS
        val numVal = "CAST(${WorkoutSummaries.VALUE} AS REAL)"
        val sql = "SELECT ${WorkoutSummaries.SENSOR_TYPE}, MAX($numVal) AS max_val " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
            "WHERE ${WorkoutSummaries.WORKOUT_ID} = ? " +
            "AND ${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND ${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND $numVal > 0 AND $numVal <= ${maxWatts.toInt()} " +
            "GROUP BY ${WorkoutSummaries.SENSOR_TYPE}"
        return executeBenchmarkQuery(summariesDb, sql, arrayOf(workoutId.toString()), enforceDurationCeilings = false)
    }

    /**
     * Queries athlete All-Time PR power benchmarks (`5s`, `1m`, `5m`, `20m`) strictly excluding
     * [excludedWorkoutId] and workouts marked `excludeFromPrs = 1`, with duration-aware ceilings
     * (`REQ-REV-023.1`, `REQ-DAT-053.1`/`.2`).
     */
    @JvmStatic
    fun queryAllTimeBenchmarksExcludingWorkout(
        summariesDb: SQLiteDatabase,
        excludedWorkoutId: Long
    ): Map<Int, Double> {
        val hasExcludeCol = hasExcludeFromPrsColumn(summariesDb)
        val ceilingSql = buildDurationCeilingSql("e.${WorkoutSummaries.SENSOR_TYPE}", "e.${WorkoutSummaries.VALUE}")
        val excludeClause = if (hasExcludeCol) "AND COALESCE(w.${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) = 0 " else ""
        val sql = "SELECT e.${WorkoutSummaries.SENSOR_TYPE}, " +
            "MAX(CAST(e.${WorkoutSummaries.VALUE} AS REAL)) AS max_val " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "INNER JOIN ${WorkoutSummaries.TABLE} w ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID} " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} != ? " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND $ceilingSql " +
            excludeClause +
            "GROUP BY e.${WorkoutSummaries.SENSOR_TYPE}"
        return executeBenchmarkQuery(
            db = summariesDb,
            sql = sql,
            selectionArgs = arrayOf(excludedWorkoutId.toString()),
            enforceDurationCeilings = true
        )
    }

    /**
     * Queries athlete 42-Day rolling PR power benchmarks (`5s`, `1m`, `5m`, `20m`) across eligible
     * workouts with `TIME_START` in `[windowEndEpochSec - 42d, windowEndEpochSec]`, strictly
     * excluding [excludedWorkoutId] (`REQ-REV-023.1`, `REQ-DAT-053`).
     */
    @JvmStatic
    fun query42DayBenchmarksExcludingWorkout(
        summariesDb: SQLiteDatabase,
        excludedWorkoutId: Long,
        windowEndEpochSec: Long
    ): Map<Int, Double> = queryRollingBenchmarksExcludingWorkout(
        summariesDb = summariesDb,
        excludedWorkoutId = excludedWorkoutId,
        window = MmpPrReferenceWindow.LAST_42_DAYS,
        windowEndEpochSec = windowEndEpochSec
    )

    /**
     * Queries athlete rolling PR power benchmarks (`5s`, `1m`, `5m`, `20m`) for [window] across
     * eligible workouts (`excludeFromPrs = 0`) with `TIME_START` in `[windowEnd - window, windowEnd]`,
     * strictly excluding [excludedWorkoutId] and enforcing duration-aware ceilings (`REQ-DAT-053`).
     */
    @JvmStatic
    fun queryRollingBenchmarksExcludingWorkout(
        summariesDb: SQLiteDatabase,
        excludedWorkoutId: Long,
        window: MmpPrReferenceWindow,
        windowEndEpochSec: Long
    ): Map<Int, Double> {
        val windowSeconds = window.rollingSeconds ?: return queryAllTimeBenchmarksExcludingWorkout(
            summariesDb,
            excludedWorkoutId
        )
        val hasExcludeCol = hasExcludeFromPrsColumn(summariesDb)
        val ceilingSql = buildDurationCeilingSql("e.${WorkoutSummaries.SENSOR_TYPE}", "e.${WorkoutSummaries.VALUE}")
        val excludeClause = if (hasExcludeCol) "AND COALESCE(w.${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) = 0 " else ""
        val windowStartEpochSec = (windowEndEpochSec - windowSeconds).coerceAtLeast(0L)
        val sql = "SELECT e.${WorkoutSummaries.SENSOR_TYPE}, " +
            "MAX(CAST(e.${WorkoutSummaries.VALUE} AS REAL)) AS max_val " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "INNER JOIN ${WorkoutSummaries.TABLE} w ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID} " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} != ? " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND $ceilingSql " +
            excludeClause +
            "AND CAST(strftime('%s', TRIM(w.${WorkoutSummaries.TIME_START})) AS INTEGER) >= ? " +
            "AND CAST(strftime('%s', TRIM(w.${WorkoutSummaries.TIME_START})) AS INTEGER) <= ? " +
            "GROUP BY e.${WorkoutSummaries.SENSOR_TYPE}"
        return executeBenchmarkQuery(
            summariesDb,
            sql,
            arrayOf(
                excludedWorkoutId.toString(),
                windowStartEpochSec.toString(),
                windowEndEpochSec.toString()
            ),
            enforceDurationCeilings = true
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

    private const val COL_META_OUTLIER_STATE = 3

    private class WorkoutSnapshotMetadata(
        val fileBaseName: String?,
        val startEpochSec: Long?,
        val isExcludedFromPrs: Boolean,
        val powerOutlierState: PowerOutlierState = PowerOutlierState.NONE
    )

    private fun evaluateSoftPowerAnomalyIfEligible(
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        workoutMeta: WorkoutSnapshotMetadata,
        loadedSamples: LoadedPowerSamples?
    ): Boolean {
        val eligible = !workoutMeta.isExcludedFromPrs && workoutMeta.powerOutlierState == PowerOutlierState.NONE
        val efSummary = if (eligible) {
            WorkoutPowerOutlierQueries.queryWorkoutEfSummary(summariesDb, workoutId)
        } else {
            null
        }
        val avgHr = efSummary?.avgHrBpm?.takeIf {
            efSummary.activeDurationSec >= PowerOutlierClassifier.MIN_QUALIFYING_DURATION_SEC &&
                it.isFinite() &&
                it >= PowerOutlierClassifier.MIN_QUALIFYING_AVG_HR_BPM
        }
        val workoutEf = if (efSummary != null && avgHr != null) {
            resolveWorkoutEfForSoftAnomaly(efSummary, avgHr, loadedSamples)
        } else {
            null
        }
        return if (efSummary != null && avgHr != null && workoutEf != null) {
            val baselineEfs = WorkoutPowerOutlierQueries.queryHistoricalQualifyingPowerEfsExcluding(
                summariesDb,
                workoutId
            )
            PowerOutlierClassifier.evaluateSoftAnomaly(
                workoutEf = workoutEf,
                activeDurationSec = efSummary.activeDurationSec,
                avgHrBpm = avgHr,
                historicalBaselineEfs = baselineEfs
            ).isSoftAnomaly
        } else {
            false
        }
    }

    private fun resolveWorkoutEfForSoftAnomaly(
        efSummary: WorkoutPowerOutlierQueries.WorkoutEfSummary,
        avgHr: Double,
        loadedSamples: LoadedPowerSamples?
    ): Double? {
        // Gate 3 guardrail #6: Prefer spike-safe plausible [0, 2500] W EF from loadedSamples when available
        val fallbackPower = efSummary.normalizedPowerWatts ?: efSummary.avgPowerWatts
        return if (loadedSamples != null && loadedSamples.powerSamples.isNotEmpty()) {
            PowerOutlierClassifier.computePlausiblePowerEf(loadedSamples.powerSamples, avgHr, fallbackPower)
        } else {
            efSummary.persistedPowerEf?.takeIf { it.isFinite() && it > 0.0 }
                ?: fallbackPower?.let { PowerPhysiologyCalculator.calculateEfficiencyFactorPower(it, avgHr) }
        }
    }

    private class CombinedBenchmarks(
        val allTime: Map<Int, Double> = emptyMap(),
        val rolling42d: Map<Int, Double> = emptyMap(),
        val rolling90d: Map<Int, Double> = emptyMap(),
        val rolling12m: Map<Int, Double> = emptyMap()
    )

    private fun queryWorkoutSnapshotMetadata(
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        hasExcludeCol: Boolean,
        hasOutlierStateCol: Boolean
    ): WorkoutSnapshotMetadata {
        val excludeExpr = if (hasExcludeCol) "COALESCE(${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0)" else "0"
        val stateExpr = if (hasOutlierStateCol) "COALESCE(${WorkoutSummaries.POWER_OUTLIER_STATE}, 0)" else "0"
        val sql = "SELECT ${WorkoutSummaries.FILE_BASE_NAME}, " +
            "CAST(strftime('%s', TRIM(${WorkoutSummaries.TIME_START})) AS INTEGER), " +
            "$excludeExpr, $stateExpr FROM ${WorkoutSummaries.TABLE} WHERE ${WorkoutSummaries.C_ID} = ? LIMIT 1"
        return try {
            summariesDb.rawQuery(sql, arrayOf(workoutId.toString())).use { readWorkoutSnapshotMetadataRow(it) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed querying workout metadata for $workoutId", e)
            WorkoutSnapshotMetadata(null, null, false, PowerOutlierState.NONE)
        }
    }

    private fun readWorkoutSnapshotMetadataRow(cursor: Cursor): WorkoutSnapshotMetadata {
        if (!cursor.moveToFirst()) return WorkoutSnapshotMetadata(null, null, false, PowerOutlierState.NONE)
        val fileBaseName = if (!cursor.isNull(0)) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        val startEpochSec = if (!cursor.isNull(1)) cursor.getLong(1).takeIf { it > 0L } else null
        val excluded = !cursor.isNull(2) && cursor.getInt(2) == 1
        val outlierState = if (!cursor.isNull(COL_META_OUTLIER_STATE)) {
            PowerOutlierState.fromDbCode(cursor.getInt(COL_META_OUTLIER_STATE))
        } else {
            PowerOutlierState.NONE
        }
        return WorkoutSnapshotMetadata(fileBaseName, startEpochSec, excluded, outlierState)
    }

    private fun queryCombinedBenchmarksExcludingWorkout(
        summariesDb: SQLiteDatabase,
        excludedWorkoutId: Long,
        windowEndEpochSec: Long,
        hasExcludeCol: Boolean
    ): CombinedBenchmarks {
        val ceilingSql = buildDurationCeilingSql("e.${WorkoutSummaries.SENSOR_TYPE}", "e.${WorkoutSummaries.VALUE}")
        val excludeClause = if (hasExcludeCol) "AND COALESCE(w.${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) = 0 " else ""
        val tsExpr = "CAST(strftime('%s', TRIM(w.${WorkoutSummaries.TIME_START})) AS INTEGER)"
        val valExpr = "CAST(e.${WorkoutSummaries.VALUE} AS REAL)"
        val start42d = (windowEndEpochSec - WINDOW_42_DAYS * SECONDS_PER_DAY).coerceAtLeast(0L)
        val start90d = (windowEndEpochSec - WINDOW_90_DAYS * SECONDS_PER_DAY).coerceAtLeast(0L)
        val start12m = (windowEndEpochSec - WINDOW_12_MONTHS_DAYS * SECONDS_PER_DAY).coerceAtLeast(0L)
        val sql = "SELECT e.${WorkoutSummaries.SENSOR_TYPE}, " +
            "MAX($valExpr) AS $COL_MAX_ALL, " +
            "MAX(CASE WHEN $tsExpr >= ? AND $tsExpr <= ? THEN $valExpr END) AS $COL_MAX_42D, " +
            "MAX(CASE WHEN $tsExpr >= ? AND $tsExpr <= ? THEN $valExpr END) AS $COL_MAX_90D, " +
            "MAX(CASE WHEN $tsExpr >= ? AND $tsExpr <= ? THEN $valExpr END) AS $COL_MAX_12M " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "INNER JOIN ${WorkoutSummaries.TABLE} w ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID} " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} != ? " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND $ceilingSql " +
            excludeClause +
            "GROUP BY e.${WorkoutSummaries.SENSOR_TYPE}"
        val args = arrayOf(
            start42d.toString(), windowEndEpochSec.toString(),
            start90d.toString(), windowEndEpochSec.toString(),
            start12m.toString(), windowEndEpochSec.toString(),
            excludedWorkoutId.toString()
        )
        return readCombinedBenchmarks(summariesDb, sql, args)
    }

    private fun readCombinedBenchmarks(
        summariesDb: SQLiteDatabase,
        sql: String,
        args: Array<String>
    ): CombinedBenchmarks {
        val allTime = LinkedHashMap<Int, Double>(BENCHMARK_MAP_CAPACITY)
        val r42d = LinkedHashMap<Int, Double>(BENCHMARK_MAP_CAPACITY)
        val r90d = LinkedHashMap<Int, Double>(BENCHMARK_MAP_CAPACITY)
        val r12m = LinkedHashMap<Int, Double>(BENCHMARK_MAP_CAPACITY)
        try {
            summariesDb.rawQuery(sql, args).use { cursor ->
                val typeIdx = cursor.getColumnIndex(WorkoutSummaries.SENSOR_TYPE)
                val allIdx = cursor.getColumnIndex(COL_MAX_ALL)
                val w42Idx = cursor.getColumnIndex(COL_MAX_42D)
                val w90Idx = cursor.getColumnIndex(COL_MAX_90D)
                val w12Idx = cursor.getColumnIndex(COL_MAX_12M)
                if (typeIdx < 0 || allIdx < 0) return CombinedBenchmarks()
                while (cursor.moveToNext()) {
                    val durationSec = SENSOR_TO_DURATION_SEC[cursor.getString(typeIdx)] ?: continue
                    recordPlausiblePr(cursor, allIdx, durationSec, allTime)
                    recordPlausiblePr(cursor, w42Idx, durationSec, r42d)
                    recordPlausiblePr(cursor, w90Idx, durationSec, r90d)
                    recordPlausiblePr(cursor, w12Idx, durationSec, r12m)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed executing combined MMP benchmark query", e)
        }
        return CombinedBenchmarks(allTime, r42d, r90d, r12m)
    }

    private fun recordPlausiblePr(
        cursor: Cursor,
        colIdx: Int,
        durationSec: Int,
        target: MutableMap<Int, Double>
    ) {
        if (colIdx < 0 || cursor.isNull(colIdx)) return
        val value = cursor.getDouble(colIdx)
        if (PowerPhysiologyCalculator.isPlausiblePrPower(durationSec, value)) {
            target[durationSec] = value
        }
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
        return loadWorkoutPowerSamplesByName(samplesDb, workoutId, queryBaseFileName(summariesDb, workoutId))
    }

    private fun loadWorkoutPowerSamplesByName(
        samplesDb: SQLiteDatabase?,
        workoutId: Long,
        baseFileName: String?
    ): LoadedPowerSamples? {
        if (samplesDb == null || !samplesDb.isOpen || baseFileName == null) return null
        return resolveValidatedSampleTableName(samplesDb, workoutId, baseFileName)?.let { tableName ->
            val sampleCols = SqliteSchemaUtils.getTableColumnNames(samplesDb, tableName)
            val hasPower = sampleCols.contains(SensorType.POWER.name) &&
                hasPositivePowerSamples(samplesDb, tableName)
            if (hasPower) {
                readWorkoutPowerSamples(samplesDb, tableName, sampleCols.contains(WorkoutSamplesDbHelper.TIME))
            } else {
                null
            }
        }
    }

    private fun resolveValidatedSampleTableName(
        samplesDb: SQLiteDatabase,
        workoutId: Long,
        baseFileName: String
    ): String? {
        val actualTableName = resolveSampleTableName(samplesDb, baseFileName) ?: return null
        return try {
            WorkoutSamplesDatabaseManager.getTableName(actualTableName)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid sample table name for workout $workoutId: $actualTableName", e)
            null
        }
    }

    private fun hasPositivePowerSamples(samplesDb: SQLiteDatabase, tableName: String): Boolean {
        val maxWattsInt = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS.toInt()
        return try {
            samplesDb.rawQuery(
                "SELECT 1 FROM $tableName WHERE \"${SensorType.POWER.name}\" > 0 " +
                    "AND \"${SensorType.POWER.name}\" <= $maxWattsInt LIMIT 1",
                null
            ).use { cursor -> cursor.moveToFirst() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed probing power column for $tableName", e)
            false
        }
    }

    private fun readWorkoutPowerSamples(
        samplesDb: SQLiteDatabase,
        tableName: String,
        hasTimeCol: Boolean
    ): LoadedPowerSamples? {
        val powerSamples = ArrayList<Double?>()
        val timestampsSec = if (hasTimeCol) ArrayList<Long?>() else emptyList<Long?>()
        val sql = if (hasTimeCol) {
            "SELECT CAST(strftime('%s', TRIM(${WorkoutSamplesDbHelper.TIME})) AS INTEGER), " +
                "\"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        } else {
            "SELECT \"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        }
        val readOk = try {
            samplesDb.rawQuery(sql, null).use { cursor ->
                collectPowerSampleRows(cursor, hasTimeCol, powerSamples, timestampsSec as? MutableList<Long?>)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed scanning samples table $tableName for MMP samples", e)
            false
        }
        return if (readOk && powerSamples.size >= MmpDensityCalculator.MIN_DURATION_SEC) {
            LoadedPowerSamples(powerSamples = powerSamples, timestampsSec = timestampsSec)
        } else {
            null
        }
    }

    private fun collectPowerSampleRows(
        cursor: Cursor,
        hasTimeCol: Boolean,
        powerSamples: MutableList<Double?>,
        timestampsSec: MutableList<Long?>?
    ) {
        while (cursor.moveToNext()) {
            if (hasTimeCol) {
                timestampsSec?.add(if (!cursor.isNull(0)) cursor.getLong(0) else null)
                powerSamples.add(if (!cursor.isNull(1)) cursor.getDouble(1) else null)
            } else {
                powerSamples.add(if (!cursor.isNull(0)) cursor.getDouble(0) else null)
            }
        }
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
        selectionArgs: Array<String>?,
        enforceDurationCeilings: Boolean
    ): Map<Int, Double> {
        val result = LinkedHashMap<Int, Double>(4)
        val flatMaxWatts = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS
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
                    val isValid = if (enforceDurationCeilings) {
                        PowerPhysiologyCalculator.isPlausiblePrPower(durationSec, value)
                    } else {
                        value.isFinite() && value > 0.0 && value <= flatMaxWatts
                    }
                    if (isValid) {
                        result[durationSec] = value
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed executing MMP benchmark query", e)
        }
        return result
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

    private fun resolveSampleTableName(samplesDb: SQLiteDatabase, baseFileName: String): String? {
        return try {
            samplesDb.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ? COLLATE NOCASE LIMIT 1",
                arrayOf(baseFileName)
            ).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed checking sample table existence for $baseFileName", e)
            null
        }
    }

    private fun persistMissingSessionPeaksBestEffort(
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        missingPeaks: Map<Int, Double>
    ): Boolean {
        val isWritableTarget = !summariesDb.isReadOnly && summariesDb.isOpen
        val hasValidInput = workoutId > 0L && missingPeaks.isNotEmpty()
        if (!isWritableTarget || !hasValidInput) return false
        val hasAccTable = hasAccumulatedSensorsTable(summariesDb)
        return try {
            persistMissingPeaksInTransaction(summariesDb, workoutId, missingPeaks, hasAccTable)
        } catch (e: Exception) {
            Log.w(TAG, "Best-effort persistence of missing MMP peaks skipped for workout $workoutId", e)
            false
        }
    }

    private fun persistMissingPeaksInTransaction(
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        missingPeaks: Map<Int, Double>,
        hasAccTable: Boolean
    ): Boolean {
        summariesDb.beginTransaction()
        try {
            var persistedAny = false
            for ((durationSec, peakWatts) in missingPeaks) {
                val sensor = DURATION_SEC_TO_SENSOR[durationSec] ?: continue
                if (upsertSingleSessionPeakRow(summariesDb, workoutId, sensor, peakWatts, hasAccTable)) {
                    persistedAny = true
                }
            }
            summariesDb.setTransactionSuccessful()
            return persistedAny
        } finally {
            summariesDb.endTransaction()
        }
    }

    private fun hasAccumulatedSensorsTable(summariesDb: SQLiteDatabase): Boolean = try {
        summariesDb.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
            arrayOf(WorkoutSummaries.TABLE_ACCUMULATED_SENSORS)
        ).use { cursor -> cursor.moveToFirst() }
    } catch (_: Exception) {
        false
    }

    private fun upsertSingleSessionPeakRow(
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        sensor: SensorType,
        peakWatts: Double,
        hasAccTable: Boolean
    ): Boolean {
        val where = "${WorkoutSummaries.WORKOUT_ID}=? AND ${WorkoutSummaries.SENSOR_TYPE}=? " +
            "AND ${WorkoutSummaries.EXTREMA_TYPE}=?"
        val cv = ContentValues(4).apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId)
            put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
            put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MAX.name)
            put(WorkoutSummaries.VALUE, peakWatts)
        }
        val args = arrayOf(workoutId.toString(), sensor.name, ExtremaType.MAX.name)
        val updated = summariesDb.update(WorkoutSummaries.TABLE_EXTREMA_VALUES, cv, where, args) > 0
        val written = updated || summariesDb.insert(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, cv) != -1L
        if (!written) return false
        if (hasAccTable) {
            val exists = summariesDb.rawQuery(
                "SELECT 1 FROM ${WorkoutSummaries.TABLE_ACCUMULATED_SENSORS} " +
                    "WHERE ${WorkoutSummaries.WORKOUT_ID} = ? " +
                    "AND ${WorkoutSummaries.SENSOR_TYPE} = ? LIMIT 1",
                arrayOf(workoutId.toString(), sensor.name)
            ).use { c -> c.moveToFirst() }
            if (!exists) {
                val accCv = ContentValues(2).apply {
                    put(WorkoutSummaries.WORKOUT_ID, workoutId)
                    put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                }
                summariesDb.insert(WorkoutSummaries.TABLE_ACCUMULATED_SENSORS, null, accCv)
            }
        }
        return true
    }
}
