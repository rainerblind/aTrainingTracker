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
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

/**
 * Selectable longitudinal comparison windows for the Fitness & Physiology MMP Curve Card
 * (`REQ-SET-138.1`, `ATT-9721`).
 */
enum class MmpTimeWindow {
    LAST_42_DAYS,
    YEAR_TO_DATE,
    LAST_12_MONTHS,
    ALL_TIME
}

/**
 * Single duration Mean-Maximal Power (MMP) benchmark with record-setting workout attribution
 * (`REQ-SET-138.1`, `REQ-SET-138.4`, `ATT-9721`).
 *
 * @property durationSeconds Benchmark interval duration in seconds (`5`, `60`, `300`, `1200`).
 * @property peakWatts Peak sustained power in Watts (`0 < peakWatts <= 2500`).
 * @property workoutId Database `_id` of the workout achieving this peak.
 * @property workoutName Display/export name of the record-setting workout.
 * @property timestampMs Workout start timestamp in epoch milliseconds.
 */
data class AthleteMmpBenchmark(
    val durationSeconds: Int,
    val peakWatts: Double,
    val workoutId: Long,
    val workoutName: String,
    val timestampMs: Long
)

/**
 * Dedicated SQLite query helper for longitudinal time-windowed MMP benchmarks (`REQ-SET-138.1`,
 * `ATT-9721`). Keeps `WorkoutSummariesDatabaseManager.java` untouched and strictly avoids upward
 * `.ui.*` or Compose imports (`ArchitectureConformanceContractTest`).
 */
object AthleteMmpBenchmarkQueries {

    private const val MILLIS_PER_DAY = 86_400_000L
    private const val DAYS_42 = 42L

    /** Minimum number of distinct valid power workouts required per duration before rendering longitudinal density (`REQ-SET-140.1`). */
    const val MIN_WORKOUTS_FOR_DENSITY: Int = 3

    val BENCHMARK_DURATIONS_SEC: List<Int> = listOf(5, 60, 300, 1200)

    private val SENSOR_TYPE_TO_DURATION_SEC: Map<String, Int> = mapOf(
        SensorType.POWER_PEAK_5S.name to 5,
        SensorType.POWER_PEAK_1M.name to 60,
        SensorType.POWER_PEAK_5M.name to 300,
        SensorType.POWER_PEAK_20M.name to 1200
    )

    /**
     * Computes the inclusive UTC epoch-second lower bound for [window] relative to [nowMs] in [zoneId],
     * or returns `null` for [MmpTimeWindow.ALL_TIME].
     */
    fun computeWindowStartEpochSec(
        window: MmpTimeWindow,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? = when (window) {
        MmpTimeWindow.LAST_42_DAYS -> (nowMs - DAYS_42 * MILLIS_PER_DAY) / 1000L
        MmpTimeWindow.YEAR_TO_DATE -> Instant.ofEpochMilli(nowMs)
            .atZone(zoneId)
            .toLocalDate()
            .withDayOfYear(1)
            .atStartOfDay(zoneId)
            .toEpochSecond()
        MmpTimeWindow.LAST_12_MONTHS -> Instant.ofEpochMilli(nowMs)
            .atZone(zoneId)
            .minusMonths(12)
            .toEpochSecond()
        MmpTimeWindow.ALL_TIME -> null
    }

    /**
     * Queries the best valid MMP benchmark (`5s`, `1m`, `5m`, `20m`) within [window] from [db],
     * filtering strictly to `extremumType = 'MAX'`, duration-dependent physiological ceilings
     * (`5s <= 2500`, `1m <= 1200`, `5m <= 700`, `20m <= 600`), and `COALESCE(w.excludeFromPrs, 0) = 0`,
     * joining `WorkoutSummaries` for `workoutId`, workout name, and start timestamp (`REQ-DAT-053`).
     *
     * Tie-breaking is strictly deterministic: highest Watts -> latest workout timestamp -> highest `workoutId`.
     */
    fun queryBenchmarks(
        db: SQLiteDatabase,
        window: MmpTimeWindow,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<AthleteMmpBenchmark> {
        if (!db.isOpen) return emptyList()

        val hasExcludeCol = SqliteSchemaUtils.hasColumn(db, WorkoutSummaries.TABLE, WorkoutSummaries.EXCLUDE_FROM_PRS)
        val ceilingSql = WorkoutMmpBenchmarkQueries.buildDurationCeilingSql(
            "e.${WorkoutSummaries.SENSOR_TYPE}",
            "e.${WorkoutSummaries.VALUE}"
        )
        val startEpochSec = computeWindowStartEpochSec(window, nowMs, zoneId)
        val epochExpr = "CAST(strftime('%s', TRIM(w.${WorkoutSummaries.TIME_START})) AS INTEGER)"

        val sqlBuilder = StringBuilder()
            .append("SELECT e.").append(WorkoutSummaries.SENSOR_TYPE).append(" AS sensor_type, ")
            .append("CAST(e.").append(WorkoutSummaries.VALUE).append(" AS REAL) AS peak_value, ")
            .append("w.").append(WorkoutSummaries.C_ID).append(" AS workout_id, ")
            .append("COALESCE(w.").append(WorkoutSummaries.WORKOUT_NAME).append(", '') AS workout_name, ")
            .append("w.").append(WorkoutSummaries.TIME_START).append(" AS time_start_str, ")
            .append(epochExpr).append(" AS time_start_epoch_s ")
            .append("FROM ").append(WorkoutSummaries.TABLE_EXTREMA_VALUES).append(" e ")
            .append("INNER JOIN ").append(WorkoutSummaries.TABLE).append(" w ")
            .append("ON e.").append(WorkoutSummaries.WORKOUT_ID).append(" = w.").append(WorkoutSummaries.C_ID).append(' ')
            .append("WHERE e.").append(WorkoutSummaries.SENSOR_TYPE)
            .append(" IN ('POWER_PEAK_5S', 'POWER_PEAK_1M', 'POWER_PEAK_5M', 'POWER_PEAK_20M') ")
            .append("AND e.").append(WorkoutSummaries.EXTREMA_TYPE).append(" = ? ")
            .append("AND ").append(ceilingSql).append(' ')

        if (hasExcludeCol) {
            sqlBuilder.append("AND COALESCE(w.").append(WorkoutSummaries.EXCLUDE_FROM_PRS).append(", 0) = 0 ")
        }

        val args = mutableListOf(ExtremaType.MAX.name)
        if (startEpochSec != null) {
            sqlBuilder.append("AND ").append(epochExpr).append(" IS NOT NULL ")
                .append("AND ").append(epochExpr).append(" >= ? ")
            args.add(startEpochSec.toString())
        }
        sqlBuilder.append("ORDER BY CAST(e.").append(WorkoutSummaries.VALUE).append(" AS REAL) DESC, ")
            .append(epochExpr).append(" DESC, ")
            .append("w.").append(WorkoutSummaries.C_ID).append(" DESC")

        val bestByDuration = HashMap<Int, AthleteMmpBenchmark>(4)
        db.rawQuery(sqlBuilder.toString(), args.toTypedArray()).use { cursor ->
            val sensorIdx = cursor.getColumnIndex("sensor_type")
            val valueIdx = cursor.getColumnIndex("peak_value")
            val workoutIdIdx = cursor.getColumnIndex("workout_id")
            val workoutNameIdx = cursor.getColumnIndex("workout_name")
            val timeStrIdx = cursor.getColumnIndex("time_start_str")
            val epochIdx = cursor.getColumnIndex("time_start_epoch_s")

            while (cursor.moveToNext()) {
                if (bestByDuration.size == BENCHMARK_DURATIONS_SEC.size) break
                val sensorName = if (sensorIdx >= 0 && !cursor.isNull(sensorIdx)) cursor.getString(sensorIdx) else continue
                val durationSec = SENSOR_TYPE_TO_DURATION_SEC[sensorName] ?: continue
                if (bestByDuration.containsKey(durationSec)) continue
                if (valueIdx < 0 || cursor.isNull(valueIdx)) continue

                val peakWatts = cursor.getDouble(valueIdx)
                if (!PowerPhysiologyCalculator.isPlausiblePrPower(durationSec, peakWatts)) continue

                val workoutId = if (workoutIdIdx >= 0 && !cursor.isNull(workoutIdIdx)) cursor.getLong(workoutIdIdx) else -1L
                val workoutName = if (workoutNameIdx >= 0 && !cursor.isNull(workoutNameIdx)) cursor.getString(workoutNameIdx) else ""
                val epochSec = if (epochIdx >= 0 && !cursor.isNull(epochIdx)) cursor.getLong(epochIdx) else 0L
                val timeStr = if (timeStrIdx >= 0 && !cursor.isNull(timeStrIdx)) cursor.getString(timeStrIdx) else null
                val timestampMs = resolveTimestampMs(epochSec, timeStr)

                bestByDuration[durationSec] = AthleteMmpBenchmark(
                    durationSeconds = durationSec,
                    peakWatts = peakWatts,
                    workoutId = workoutId,
                    workoutName = workoutName,
                    timestampMs = timestampMs
                )
            }
        }

        return BENCHMARK_DURATIONS_SEC.mapNotNull { bestByDuration[it] }
    }

    /**
     * Queries all valid per-workout MMP peak samples (`5s`, `1m`, `5m`, `20m`) within [window] from [db]
     * in a single SQLite pass (`REQ-SET-140.1`, `REQ-DAT-053`, `ATT-9821`, `ATT-9817`).
     *
     * Groups strictly by `(e.workoutId, e.sensorType)` using `MAX(e.value)` so duplicate rows within
     * a single workout cannot inflate workout sample counts, and applies the identical `extremumType = 'MAX'`,
     * duration-dependent physiological ceilings, and `COALESCE(w.excludeFromPrs, 0) = 0` guards as [queryBenchmarks].
     */
    fun queryPeakDistributions(
        db: SQLiteDatabase,
        window: MmpTimeWindow,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Map<Int, List<Double>> {
        if (!db.isOpen) return emptyMap()

        val hasExcludeCol = SqliteSchemaUtils.hasColumn(db, WorkoutSummaries.TABLE, WorkoutSummaries.EXCLUDE_FROM_PRS)
        val ceilingSql = WorkoutMmpBenchmarkQueries.buildDurationCeilingSql(
            "e.${WorkoutSummaries.SENSOR_TYPE}",
            "e.${WorkoutSummaries.VALUE}"
        )
        val startEpochSec = computeWindowStartEpochSec(window, nowMs, zoneId)
        val epochExpr = "CAST(strftime('%s', TRIM(w.${WorkoutSummaries.TIME_START})) AS INTEGER)"

        val sqlBuilder = StringBuilder()
            .append("SELECT e.").append(WorkoutSummaries.SENSOR_TYPE).append(" AS sensor_type, ")
            .append("MAX(CAST(e.").append(WorkoutSummaries.VALUE).append(" AS REAL)) AS peak_value ")
            .append("FROM ").append(WorkoutSummaries.TABLE_EXTREMA_VALUES).append(" e ")
            .append("INNER JOIN ").append(WorkoutSummaries.TABLE).append(" w ")
            .append("ON e.").append(WorkoutSummaries.WORKOUT_ID).append(" = w.").append(WorkoutSummaries.C_ID).append(' ')
            .append("WHERE e.").append(WorkoutSummaries.SENSOR_TYPE)
            .append(" IN ('POWER_PEAK_5S', 'POWER_PEAK_1M', 'POWER_PEAK_5M', 'POWER_PEAK_20M') ")
            .append("AND e.").append(WorkoutSummaries.EXTREMA_TYPE).append(" = ? ")
            .append("AND ").append(ceilingSql).append(' ')

        if (hasExcludeCol) {
            sqlBuilder.append("AND COALESCE(w.").append(WorkoutSummaries.EXCLUDE_FROM_PRS).append(", 0) = 0 ")
        }

        val args = mutableListOf(ExtremaType.MAX.name)
        if (startEpochSec != null) {
            sqlBuilder.append("AND ").append(epochExpr).append(" IS NOT NULL ")
                .append("AND ").append(epochExpr).append(" >= ? ")
            args.add(startEpochSec.toString())
        }
        sqlBuilder.append("GROUP BY e.").append(WorkoutSummaries.WORKOUT_ID)
            .append(", e.").append(WorkoutSummaries.SENSOR_TYPE)

        val buckets = LinkedHashMap<Int, MutableList<Double>>(BENCHMARK_DURATIONS_SEC.size)
        for (duration in BENCHMARK_DURATIONS_SEC) {
            buckets[duration] = ArrayList()
        }

        db.rawQuery(sqlBuilder.toString(), args.toTypedArray()).use { cursor ->
            val sensorIdx = cursor.getColumnIndex("sensor_type")
            val valueIdx = cursor.getColumnIndex("peak_value")

            while (cursor.moveToNext()) {
                val sensorName = if (sensorIdx >= 0 && !cursor.isNull(sensorIdx)) cursor.getString(sensorIdx) else continue
                val durationSec = SENSOR_TYPE_TO_DURATION_SEC[sensorName] ?: continue
                if (valueIdx < 0 || cursor.isNull(valueIdx)) continue

                val peakWatts = cursor.getDouble(valueIdx)
                if (!PowerPhysiologyCalculator.isPlausiblePrPower(durationSec, peakWatts)) continue

                buckets[durationSec]?.add(peakWatts)
            }
        }

        val result = LinkedHashMap<Int, List<Double>>(BENCHMARK_DURATIONS_SEC.size)
        for ((duration, values) in buckets) {
            if (values.isNotEmpty()) {
                result[duration] = values
            }
        }
        return result
    }

    /**
     * Queries longitudinal per-workout peak distributions for [window] and computes a 2D Gaussian-KDE
     * [MmpDensityGrid] via shared [MmpDensityCalculator.computeGridFromDurationSamples] (`REQ-SET-140.1`,
     * `ATT-9821`).
     *
     * Enforces [minWorkoutsPerColumn] (default `3`): any duration with fewer than `3` valid distinct
     * power workouts is omitted, and windows with `< 3` power workouts return [MmpDensityGrid.EMPTY]
     * (`isAvailable = false`) so isolated rides never render a misleading cloud.
     */
    fun queryDensityGrid(
        db: SQLiteDatabase,
        window: MmpTimeWindow,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        minWorkoutsPerColumn: Int = MIN_WORKOUTS_FOR_DENSITY
    ): MmpDensityGrid {
        val distributions = queryPeakDistributions(db, window, nowMs, zoneId)
        if (distributions.isEmpty()) return MmpDensityGrid.EMPTY
        return MmpDensityCalculator.computeGridFromDurationSamples(
            samplesByDurationSec = distributions,
            minSamplesPerColumn = minWorkoutsPerColumn.coerceAtLeast(1)
        )
    }

    internal fun resolveTimestampMs(epochSec: Long, timeStartStr: String?): Long {
        if (epochSec > 0L) return epochSec * 1000L
        if (timeStartStr.isNullOrBlank()) return 0L
        val trimmed = timeStartStr.trim()
        val formats = arrayOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd")
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ROOT).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(trimmed)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }
}
