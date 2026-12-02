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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

private const val HOURS_IN_DAY = 24
private const val DAYS_IN_WEEK = 7
private const val MONTHS_PER_YEAR = 12
private const val MIN_VALID_YEAR = 1990
private const val SECONDS_PER_HOUR = 3600.0
private const val CHART_METERS_PER_KM = 1000.0
private const val MIN_PLAUSIBLE_ALTITUDE_M = -500.0
private const val MAX_PLAUSIBLE_ALTITUDE_M = 9_000.0

/**
 * Encapsulated read-only SQLite aggregation queries for My Sporting Journey's custom Canvas
 * visualizations (`REQ-SPT-008`, `ATT-9839`).
 *
 * Accepts an open [SQLiteDatabase] and [InsightQuerySchema] from allowlisted
 * [SportingJourneyRepository] with zero `*DatabaseManager` references (`REQ-PRO-050.1`).
 */
internal object SportingJourneyChartQueries {

    fun queryCircadianDistribution(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): SportingCircadianDistribution {
        val hourlyBuckets = queryHourlyBuckets(db, schema, filter)
        val weekdayBuckets = queryWeekdayBuckets(db, schema, filter)
        val peakBucket = hourlyBuckets
            .filter { it.workoutCount > 0 }
            .maxWithOrNull(
                compareBy<SportingHourlyBucket> { it.workoutCount }
                    .thenBy { it.activeHours }
                    .thenByDescending { it.hour }
            )
        return SportingCircadianDistribution(
            hourlyBuckets = hourlyBuckets,
            weekdayBuckets = weekdayBuckets,
            peakHour = peakBucket?.hour,
            peakHourCount = peakBucket?.workoutCount ?: 0,
            dayPeriodSplit = SportingJourneyCalculator.computeDayPeriodSplit(hourlyBuckets)
        )
    }

    fun queryRhythmSeries(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): SportingRhythmSeries = when (filter.horizon) {
        is SportingHorizon.Year -> SportingRhythmSeries(
            isMonthly = true,
            buckets = queryMonthlyRhythmBuckets(db, schema, filter)
        )
        is SportingHorizon.AllTime -> SportingRhythmSeries(
            isMonthly = false,
            buckets = queryYearlyRhythmBuckets(db, schema, filter)
        )
    }

    fun queryHighestAltitudePoint(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        locale: Locale
    ): SportingHighestAltitudePoint? {
        val query = """
            SELECT w.${schema.idCol} AS w_id,
                   w.${schema.nameCol} AS w_name,
                   w.${schema.timeStartCol} AS w_time,
                   e.${schema.extremaValueCol} AS alt_m
            FROM ${schema.table} w
            INNER JOIN ${schema.extremaTable} e ON w.${schema.idCol} = e.${schema.extremaWorkoutIdCol}
            WHERE ${filter.whereSqlJoined}
              AND e.${schema.extremaSensorTypeCol} = '${SensorType.ALTITUDE.name}'
              AND e.${schema.extremaTypeCol} = '${ExtremaType.MAX.name}'
              AND e.${schema.extremaValueCol} >= $MIN_PLAUSIBLE_ALTITUDE_M
              AND e.${schema.extremaValueCol} <= $MAX_PLAUSIBLE_ALTITUDE_M
            ORDER BY e.${schema.extremaValueCol} DESC, w.${schema.timeStartCol} DESC
            LIMIT 1
        """.trimIndent()
        val displayFormat = SimpleDateFormat("d MMM yyyy", locale)
        return try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readHighestAltitudeRow(cursor, displayFormat)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun queryHourlyBuckets(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): List<SportingHourlyBucket> {
        val counts = IntArray(HOURS_IN_DAY)
        val activeHrs = DoubleArray(HOURS_IN_DAY)
        val query = """
            SELECT CAST(strftime('%H', ${schema.timeStartCol}, 'localtime') AS INTEGER) AS hr,
                   COUNT(*) AS cnt,
                   IFNULL(SUM(${schema.activeTimeCol}), 0) AS active_s
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.timeStartCol} IS NOT NULL
            GROUP BY hr
            ORDER BY hr ASC
        """.trimIndent()
        try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readHourlyCursor(cursor, counts, activeHrs)
            }
        } catch (_: Throwable) {
            // Preserve zeroed fallback
        }
        return List(HOURS_IN_DAY) { hour ->
            SportingHourlyBucket(
                hour = hour,
                workoutCount = counts[hour],
                activeHours = activeHrs[hour]
            )
        }
    }

    private fun readHourlyCursor(cursor: Cursor, counts: IntArray, activeHrs: DoubleArray) {
        val hrIdx = cursor.getColumnIndexOrThrow("hr")
        val cntIdx = cursor.getColumnIndexOrThrow("cnt")
        val actIdx = cursor.getColumnIndexOrThrow("active_s")
        while (cursor.moveToNext()) {
            if (cursor.isNull(hrIdx)) continue
            val hour = cursor.getInt(hrIdx)
            if (hour in 0 until HOURS_IN_DAY) {
                counts[hour] = cursor.getInt(cntIdx).coerceAtLeast(0)
                activeHrs[hour] = cursor.getLong(actIdx).coerceAtLeast(0L).toDouble() / SECONDS_PER_HOUR
            }
        }
    }

    private fun queryWeekdayBuckets(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): List<SportingWeekdayBucket> {
        val counts = IntArray(DAYS_IN_WEEK)
        val query = """
            SELECT CAST(strftime('%w', ${schema.timeStartCol}, 'localtime') AS INTEGER) AS dow,
                   COUNT(*) AS cnt
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.timeStartCol} IS NOT NULL
            GROUP BY dow
            ORDER BY dow ASC
        """.trimIndent()
        try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readWeekdayCursor(cursor, counts)
            }
        } catch (_: Throwable) {
            // Preserve zeroed fallback
        }
        return List(DAYS_IN_WEEK) { dow ->
            SportingWeekdayBucket(dayOfWeek = dow, workoutCount = counts[dow])
        }
    }

    private fun readWeekdayCursor(cursor: Cursor, counts: IntArray) {
        val dowIdx = cursor.getColumnIndexOrThrow("dow")
        val cntIdx = cursor.getColumnIndexOrThrow("cnt")
        while (cursor.moveToNext()) {
            if (cursor.isNull(dowIdx)) continue
            val dow = cursor.getInt(dowIdx)
            if (dow in 0 until DAYS_IN_WEEK) {
                counts[dow] = cursor.getInt(cntIdx).coerceAtLeast(0)
            }
        }
    }

    private fun queryMonthlyRhythmBuckets(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): List<SportingRhythmBucket> {
        val distKm = DoubleArray(MONTHS_PER_YEAR)
        val activeHrs = DoubleArray(MONTHS_PER_YEAR)
        val counts = IntArray(MONTHS_PER_YEAR)
        val query = """
            SELECT CAST(strftime('%m', ${schema.timeStartCol}, 'localtime') AS INTEGER) AS mo,
                   COUNT(*) AS cnt,
                   IFNULL(SUM(${schema.distanceCol}), 0.0) AS sum_dist,
                   IFNULL(SUM(${schema.activeTimeCol}), 0) AS sum_active_s
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.timeStartCol} IS NOT NULL
            GROUP BY mo
            ORDER BY mo ASC
        """.trimIndent()
        try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readMonthlyRhythmCursor(cursor, counts, distKm, activeHrs)
            }
        } catch (_: Throwable) {
            // Preserve empty buckets
        }
        return List(MONTHS_PER_YEAR) { idx ->
            SportingRhythmBucket(
                key = idx + 1,
                isMonthly = true,
                distanceKm = distKm[idx],
                activeHours = activeHrs[idx],
                workoutCount = counts[idx]
            )
        }
    }

    private fun readMonthlyRhythmCursor(
        cursor: Cursor,
        counts: IntArray,
        distKm: DoubleArray,
        activeHrs: DoubleArray
    ) {
        val moIdx = cursor.getColumnIndexOrThrow("mo")
        val cntIdx = cursor.getColumnIndexOrThrow("cnt")
        val distIdx = cursor.getColumnIndexOrThrow("sum_dist")
        val actIdx = cursor.getColumnIndexOrThrow("sum_active_s")
        while (cursor.moveToNext()) {
            if (cursor.isNull(moIdx)) continue
            val mo = cursor.getInt(moIdx)
            if (mo in 1..MONTHS_PER_YEAR) {
                val idx = mo - 1
                counts[idx] = cursor.getInt(cntIdx).coerceAtLeast(0)
                distKm[idx] = cursor.getDouble(distIdx).coerceAtLeast(0.0) / CHART_METERS_PER_KM
                activeHrs[idx] = cursor.getLong(actIdx).coerceAtLeast(0L).toDouble() / SECONDS_PER_HOUR
            }
        }
    }

    private fun queryYearlyRhythmBuckets(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): List<SportingRhythmBucket> {
        val query = """
            SELECT CAST(strftime('%Y', ${schema.timeStartCol}, 'localtime') AS INTEGER) AS yr,
                   COUNT(*) AS cnt,
                   IFNULL(SUM(${schema.distanceCol}), 0.0) AS sum_dist,
                   IFNULL(SUM(${schema.activeTimeCol}), 0) AS sum_active_s
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.timeStartCol} IS NOT NULL
            GROUP BY yr
            HAVING yr > $MIN_VALID_YEAR
            ORDER BY yr ASC
        """.trimIndent()
        return try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readYearlyRhythmCursor(cursor)
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun readYearlyRhythmCursor(cursor: Cursor): List<SportingRhythmBucket> {
        val result = mutableListOf<SportingRhythmBucket>()
        val yrIdx = cursor.getColumnIndexOrThrow("yr")
        val cntIdx = cursor.getColumnIndexOrThrow("cnt")
        val distIdx = cursor.getColumnIndexOrThrow("sum_dist")
        val actIdx = cursor.getColumnIndexOrThrow("sum_active_s")
        while (cursor.moveToNext()) {
            if (cursor.isNull(yrIdx)) continue
            result.add(
                SportingRhythmBucket(
                    key = cursor.getInt(yrIdx),
                    isMonthly = false,
                    distanceKm = cursor.getDouble(distIdx).coerceAtLeast(0.0) / CHART_METERS_PER_KM,
                    activeHours = cursor.getLong(actIdx).coerceAtLeast(0L).toDouble() / SECONDS_PER_HOUR,
                    workoutCount = cursor.getInt(cntIdx).coerceAtLeast(0)
                )
            )
        }
        return result
    }

    private fun readHighestAltitudeRow(
        cursor: Cursor,
        displayFormat: SimpleDateFormat
    ): SportingHighestAltitudePoint? {
        val altIdx = cursor.getColumnIndexOrThrow("alt_m")
        if (!cursor.moveToFirst() || cursor.isNull(altIdx)) return null
        val altMeters = cursor.getDouble(altIdx)
        return if (altMeters.isFinite()) {
            val wIdIdx = cursor.getColumnIndexOrThrow("w_id")
            val nameIdx = cursor.getColumnIndexOrThrow("w_name")
            val timeIdx = cursor.getColumnIndexOrThrow("w_time")
            val rawName = if (cursor.isNull(nameIdx)) "" else cursor.getString(nameIdx).orEmpty().trim()
            val rawTime = if (cursor.isNull(timeIdx)) null else cursor.getString(timeIdx)
            SportingHighestAltitudePoint(
                altitudeMeters = altMeters.roundToInt(),
                workoutId = cursor.getLong(wIdIdx),
                workoutName = rawName,
                dateFormatted = formatUtcDbDate(rawTime, displayFormat)
            )
        } else {
            null
        }
    }

    private fun formatUtcDbDate(rawDate: String?, displayFormat: SimpleDateFormat): String {
        if (rawDate.isNullOrBlank()) return ""
        val dbFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return try {
            dbFormat.parse(rawDate)?.let { displayFormat.format(it) } ?: rawDate
        } catch (_: Throwable) {
            rawDate
        }
    }
}
