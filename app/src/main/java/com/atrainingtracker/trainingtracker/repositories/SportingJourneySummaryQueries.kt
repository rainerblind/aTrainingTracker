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
import android.content.res.Resources
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.ui.sportingjourney.InsightQueryFilter
import com.atrainingtracker.trainingtracker.ui.sportingjourney.InsightQuerySchema
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingHorizon
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingMilestone
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingSportFilter
import com.atrainingtracker.trainingtracker.ui.sportingjourney.WorkoutSummaryQuerySchema
import kotlinx.coroutines.CancellationException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

private const val MONTHS_IN_YEAR = 12
private const val MIN_VALID_YEAR = 1990
private const val EARLY_MORNING_HOUR_CUTOFF = 7
private const val REPO_METERS_PER_KM = 1000.0
private const val SECONDS_PER_MINUTE = 60.0
private const val MAX_CADENCE_RPM = 250
private const val MIN_HR_BPM = 30
private const val MAX_HR_BPM = 240
private const val MAX_POWER_WATTS = 2000

/**
 * Executes a recoverable SQLite or cross-DB metadata read while strictly rethrowing
 * [CancellationException] and never swallowing JVM [Error]s (`REQ-SPT-010.3`).
 */
@Suppress("TooGenericExceptionCaught")
internal inline fun <T> runRecoverableSql(fallback: T, block: () -> T): T = try {
    block()
} catch (ce: CancellationException) {
    throw ce
} catch (_: SQLiteException) {
    fallback
} catch (_: Exception) {
    fallback
}

internal data class HeroTotalsRow(
    val totalWorkouts: Int = 0,
    val totalDistanceM: Double = 0.0,
    val totalActiveS: Long = 0L,
    val totalElevationM: Int = 0,
    val firstWorkoutDateStr: String? = null
)

internal data class RecurringClustersRow(
    val recurringRoutesCount: Int = 0,
    val ritualCount: Int = 0
)

internal data class HiddenGemsExtremaTotals(
    val cadenceRidesCount: Int = 0,
    val totalRevolutions: Long = 0L,
    val hrWorkoutsCount: Int = 0,
    val totalHeartbeats: Long = 0L,
    val powerWorkoutsCount: Int = 0,
    val totalMechanicalKj: Double = 0.0
)

internal data class LifetimeAnchor(
    val firstWorkoutDateFormatted: String?,
    val daysSinceFirst: Long
)

internal data class MilestonesBundle(
    val milestones: List<SportingMilestone>,
    val longestWorkoutKm: Double
)

internal data class MilestoneFormatConfig(
    val context: Context,
    val isImperial: Boolean,
    val locale: Locale,
    val dbDateFormat: SimpleDateFormat,
    val displayDateFormat: SimpleDateFormat,
    val fallbackFirstWorkoutDate: String?
)

internal fun buildJourneyFilter(
    horizon: SportingHorizon,
    sportFilter: SportingSportFilter
): InsightQueryFilter {
    val whereClauses = mutableListOf("${WorkoutSummaries.FINISHED} = 1")
    val whereClausesJoined = mutableListOf("w.${WorkoutSummaries.FINISHED} = 1")
    val selectionArgs = mutableListOf<String>()
    when (sportFilter) {
        SportingSportFilter.ALL -> Unit
        SportingSportFilter.CYCLING -> {
            whereClauses.add("${WorkoutSummaries.B_SPORT} = 'BIKE'")
            whereClausesJoined.add("w.${WorkoutSummaries.B_SPORT} = 'BIKE'")
        }
        SportingSportFilter.RUNNING -> {
            whereClauses.add("${WorkoutSummaries.B_SPORT} = 'RUN'")
            whereClausesJoined.add("w.${WorkoutSummaries.B_SPORT} = 'RUN'")
        }
    }
    if (horizon is SportingHorizon.Year) {
        val yearClause =
            "CAST(strftime('%Y', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) = ?"
        val joinedClause =
            "CAST(strftime('%Y', w.${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) = ?"
        whereClauses.add(yearClause)
        whereClausesJoined.add(joinedClause)
        selectionArgs.add(horizon.year.toString())
    }
    return InsightQueryFilter(
        horizon = horizon,
        sportFilter = sportFilter,
        whereSql = whereClauses.joinToString(" AND "),
        whereSqlJoined = whereClausesJoined.joinToString(" AND "),
        argsArray = if (selectionArgs.isEmpty()) null else selectionArgs.toTypedArray()
    )
}

internal fun queryDistinctAvailableYears(db: SQLiteDatabase): List<Int> {
    val years = mutableListOf<Int>()
    val query = """
        SELECT DISTINCT
            CAST(strftime('%Y', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS yr
        FROM ${WorkoutSummaries.TABLE}
        WHERE ${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} IS NOT NULL
        ORDER BY yr DESC
    """.trimIndent()
    runRecoverableSql(Unit) {
        db.rawQuery(query, null).use { cursor ->
            val yrIdx = cursor.getColumnIndex("yr")
            while (cursor.moveToNext()) {
                if (yrIdx >= 0 && !cursor.isNull(yrIdx)) {
                    val year = cursor.getInt(yrIdx)
                    if (year > MIN_VALID_YEAR) years.add(year)
                }
            }
        }
    }
    return years
}

internal fun queryHeroTotalsRow(db: SQLiteDatabase, filter: InsightQueryFilter): HeroTotalsRow {
    val heroQuery = """
        SELECT
            COUNT(*) AS total_count,
            IFNULL(SUM(${WorkoutSummaries.DISTANCE_TOTAL_m}), 0.0) AS sum_dist,
            IFNULL(SUM(${WorkoutSummaries.TIME_ACTIVE_s}), 0) AS sum_active_s,
            IFNULL(SUM(${WorkoutSummaries.ASCENDING}), 0) AS sum_elevation,
            MIN(${WorkoutSummaries.TIME_START}) AS first_time
        FROM ${WorkoutSummaries.TABLE}
        WHERE ${filter.whereSql}
    """.trimIndent()
    return runRecoverableSql(HeroTotalsRow()) {
        db.rawQuery(heroQuery, filter.argsArray).use { cursor ->
            if (cursor.moveToFirst()) {
                HeroTotalsRow(
                    totalWorkouts = cursor.getInt(cursor.getColumnIndexOrThrow("total_count")),
                    totalDistanceM = cursor.getDouble(cursor.getColumnIndexOrThrow("sum_dist")),
                    totalActiveS = cursor.getLong(cursor.getColumnIndexOrThrow("sum_active_s")),
                    totalElevationM = cursor.getInt(cursor.getColumnIndexOrThrow("sum_elevation")),
                    firstWorkoutDateStr = cursor.getString(cursor.getColumnIndexOrThrow("first_time"))
                )
            } else {
                HeroTotalsRow()
            }
        }
    }
}

internal fun queryRecurringClusters(
    db: SQLiteDatabase,
    filter: InsightQueryFilter
): RecurringClustersRow {
    val recurringQuery = """
        SELECT
            COUNT(*) AS recurring_cluster_count,
            IFNULL(SUM(cluster_workouts), 0) AS recurring_workouts_count
        FROM (
            SELECT ${WorkoutSummaries.CLUSTER_ID}, COUNT(*) AS cluster_workouts
            FROM ${WorkoutSummaries.TABLE}
            WHERE ${filter.whereSql} AND ${WorkoutSummaries.CLUSTER_ID} > 0
            GROUP BY ${WorkoutSummaries.CLUSTER_ID}
            HAVING COUNT(*) >= 3
        )
    """.trimIndent()
    return runRecoverableSql(RecurringClustersRow()) {
        db.rawQuery(recurringQuery, filter.argsArray).use { cursor ->
            if (cursor.moveToFirst()) {
                RecurringClustersRow(
                    recurringRoutesCount = cursor.getInt(
                        cursor.getColumnIndexOrThrow("recurring_cluster_count")
                    ),
                    ritualCount = cursor.getInt(
                        cursor.getColumnIndexOrThrow("recurring_workouts_count")
                    )
                )
            } else {
                RecurringClustersRow()
            }
        }
    }
}

internal fun queryMostActiveSlot(
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    strftimePattern: String,
    alias: String
): Int? {
    val query = """
        SELECT CAST(strftime('$strftimePattern', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS $alias,
               COUNT(*) AS cnt
        FROM ${WorkoutSummaries.TABLE}
        WHERE ${filter.whereSql} AND ${WorkoutSummaries.TIME_START} IS NOT NULL
        GROUP BY $alias
        ORDER BY cnt DESC
        LIMIT 1
    """.trimIndent()
    return runRecoverableSql(null) {
        db.rawQuery(query, filter.argsArray).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(cursor.getColumnIndexOrThrow(alias)) else null
        }
    }
}

internal fun queryChronotypeCounts(
    db: SQLiteDatabase,
    filter: InsightQueryFilter
): Pair<Int, Int> {
    val hourExpr = "CAST(strftime('%H', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER)"
    val monthExpr = "strftime('%m', ${WorkoutSummaries.TIME_START}, 'localtime')"
    val query = """
        SELECT
            IFNULL(SUM(CASE WHEN $hourExpr < $EARLY_MORNING_HOUR_CUTOFF THEN 1 ELSE 0 END), 0) AS early_cnt,
            IFNULL(SUM(CASE WHEN $monthExpr IN ('11', '12', '01', '02', '03') THEN 1 ELSE 0 END), 0) AS winter_cnt
        FROM ${WorkoutSummaries.TABLE}
        WHERE ${filter.whereSql} AND ${WorkoutSummaries.TIME_START} IS NOT NULL
    """.trimIndent()
    return runRecoverableSql(0 to 0) {
        db.rawQuery(query, filter.argsArray).use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getInt(cursor.getColumnIndexOrThrow("early_cnt")) to
                    cursor.getInt(cursor.getColumnIndexOrThrow("winter_cnt"))
            } else {
                0 to 0
            }
        }
    }
}

internal fun queryGlobalLifetimeAnchor(
    db: SQLiteDatabase,
    fallbackDateStr: String?,
    dbDateFormat: SimpleDateFormat,
    displayDateFormat: SimpleDateFormat
): LifetimeAnchor {
    val globalQuery = """
        SELECT MIN(${WorkoutSummaries.TIME_START}) AS global_first_time
        FROM ${WorkoutSummaries.TABLE}
        WHERE ${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} IS NOT NULL
    """.trimIndent()
    val globalFirst = runRecoverableSql<String?>(null) {
        db.rawQuery(globalQuery, null).use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(cursor.getColumnIndexOrThrow("global_first_time"))
            } else {
                null
            }
        }
    }
    val lifetimeDateStr = globalFirst ?: fallbackDateStr
    if (lifetimeDateStr.isNullOrBlank()) return LifetimeAnchor(null, 0L)
    return try {
        val parsed = dbDateFormat.parse(lifetimeDateStr)
        if (parsed != null) {
            val diffMs = System.currentTimeMillis() - parsed.time
            LifetimeAnchor(
                firstWorkoutDateFormatted = displayDateFormat.format(parsed),
                daysSinceFirst = TimeUnit.MILLISECONDS.toDays(diffMs).coerceAtLeast(1L)
            )
        } else {
            LifetimeAnchor(null, 0L)
        }
    } catch (_: ParseException) {
        LifetimeAnchor(lifetimeDateStr, 0L)
    }
}

internal fun queryMilestonesBundle(
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    config: MilestoneFormatConfig
): MilestonesBundle {
    val milestones = mutableListOf<SportingMilestone>()
    queryFirstWorkoutMilestone(db, filter, config)?.let(milestones::add)
    val (longestMilestone, longestKm) = queryLongestWorkoutMilestone(db, filter, config)
    longestMilestone?.let(milestones::add)
    queryHighestClimbMilestone(db, filter, config)?.let(milestones::add)
    queryBusiestMonthMilestone(db, filter, config)?.let(milestones::add)
    return MilestonesBundle(milestones = milestones, longestWorkoutKm = longestKm)
}

private fun queryFirstWorkoutMilestone(
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    config: MilestoneFormatConfig
): SportingMilestone? {
    val cols = "${WorkoutSummaries.C_ID}, ${WorkoutSummaries.WORKOUT_NAME}, " +
        "${WorkoutSummaries.TIME_START}, ${WorkoutSummaries.DISTANCE_TOTAL_m}"
    val query = """
        SELECT $cols FROM ${WorkoutSummaries.TABLE}
        WHERE ${filter.whereSql} AND ${WorkoutSummaries.TIME_START} IS NOT NULL
        ORDER BY ${WorkoutSummaries.TIME_START} ASC
        LIMIT 1
    """.trimIndent()
    return runRecoverableSql<SportingMilestone?>(null) {
        db.rawQuery(query, filter.argsArray).use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val wId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
            val distM = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m))
            val rawStart = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START))
            val subtitle = formatDbDate(rawStart, config.dbDateFormat, config.displayDateFormat)
                ?: config.fallbackFirstWorkoutDate.orEmpty()
            SportingMilestone(
                id = "first_workout",
                emoji = "🌱",
                title = safeGetString(
                    config.context,
                    R.string.sporting_journey_milestone_first_title,
                    "First Recorded Workout"
                ),
                subtitle = subtitle,
                value = formatMilestoneDistance(distM, 1, config.isImperial, config.locale),
                workoutId = wId
            )
        }
    }
}

private fun queryLongestWorkoutMilestone(
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    config: MilestoneFormatConfig
): Pair<SportingMilestone?, Double> {
    val cols = "${WorkoutSummaries.C_ID}, ${WorkoutSummaries.WORKOUT_NAME}, " +
        "${WorkoutSummaries.DISTANCE_TOTAL_m}, ${WorkoutSummaries.TIME_START}"
    val query = """
        SELECT $cols FROM ${WorkoutSummaries.TABLE}
        WHERE ${filter.whereSql}
        ORDER BY ${WorkoutSummaries.DISTANCE_TOTAL_m} DESC
        LIMIT 1
    """.trimIndent()
    return runRecoverableSql<Pair<SportingMilestone?, Double>>(null to 0.0) {
        db.rawQuery(query, filter.argsArray).use { cursor ->
            if (!cursor.moveToFirst()) return@use null to 0.0
            val wId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
            val distM = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m))
            val name = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME))
            val rawDate = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START))
            val dateLabel = formatDbDate(rawDate, config.dbDateFormat, config.displayDateFormat).orEmpty()
            val milestone = SportingMilestone(
                id = "longest_workout",
                emoji = "🏆",
                title = safeGetString(
                    config.context,
                    R.string.sporting_journey_milestone_longest_title,
                    "Longest Single Workout"
                ),
                subtitle = name?.takeIf { it.isNotBlank() } ?: dateLabel,
                value = formatMilestoneDistance(distM, 1, config.isImperial, config.locale),
                workoutId = wId
            )
            milestone to (distM / REPO_METERS_PER_KM)
        }
    }
}

private fun queryHighestClimbMilestone(
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    config: MilestoneFormatConfig
): SportingMilestone? {
    val cols = "${WorkoutSummaries.C_ID}, ${WorkoutSummaries.WORKOUT_NAME}, " +
        "${WorkoutSummaries.ASCENDING}, ${WorkoutSummaries.TIME_START}"
    val query = """
        SELECT $cols FROM ${WorkoutSummaries.TABLE}
        WHERE ${filter.whereSql}
        ORDER BY ${WorkoutSummaries.ASCENDING} DESC
        LIMIT 1
    """.trimIndent()
    return runRecoverableSql<SportingMilestone?>(null) {
        db.rawQuery(query, filter.argsArray).use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val wId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
            val climbM = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.ASCENDING))
            val name = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME))
            val rawDate = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START))
            val dateLabel = formatDbDate(rawDate, config.dbDateFormat, config.displayDateFormat).orEmpty()
            SportingMilestone(
                id = "highest_climb",
                emoji = "⛰️",
                title = safeGetString(
                    config.context,
                    R.string.sporting_journey_milestone_climb_title,
                    "Highest Single Climb"
                ),
                subtitle = name?.takeIf { it.isNotBlank() } ?: dateLabel,
                value = formatMilestoneElevation(climbM, config.isImperial, config.locale),
                workoutId = wId
            )
        }
    }
}

private fun queryBusiestMonthMilestone(
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    config: MilestoneFormatConfig
): SportingMilestone? {
    val query = """
        SELECT strftime('%Y-%m', ${WorkoutSummaries.TIME_START}, 'localtime') AS ym,
               COUNT(*) AS cnt,
               SUM(${WorkoutSummaries.DISTANCE_TOTAL_m}) AS dist_m
        FROM ${WorkoutSummaries.TABLE}
        WHERE ${filter.whereSql} AND ${WorkoutSummaries.TIME_START} IS NOT NULL
        GROUP BY ym
        ORDER BY cnt DESC
        LIMIT 1
    """.trimIndent()
    return runRecoverableSql<SportingMilestone?>(null) {
        db.rawQuery(query, filter.argsArray).use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val ym = cursor.getString(cursor.getColumnIndexOrThrow("ym"))
            val cnt = cursor.getInt(cursor.getColumnIndexOrThrow("cnt"))
            val distM = cursor.getDouble(cursor.getColumnIndexOrThrow("dist_m"))
            val workoutsWord = safeGetString(
                config.context,
                R.string.sporting_journey_hero_workouts_label,
                "workouts"
            ).lowercase(config.locale)
            SportingMilestone(
                id = "busiest_month",
                emoji = "🔥",
                title = safeGetString(
                    config.context,
                    R.string.sporting_journey_milestone_active_month_title,
                    "Most Active Month"
                ),
                subtitle = "$ym ($cnt $workoutsWord)",
                value = formatMilestoneDistance(distM, 0, config.isImperial, config.locale)
            )
        }
    }
}

internal fun queryConsolidatedHiddenGemsExtrema(
    db: SQLiteDatabase,
    filter: InsightQueryFilter
): HiddenGemsExtremaTotals {
    val query = buildHiddenGemsExtremaSql(filter.whereSqlJoined, filter.sportFilter)
    return runRecoverableSql(HiddenGemsExtremaTotals()) {
        db.rawQuery(query, filter.argsArray).use { cursor ->
            if (cursor.moveToFirst()) {
                HiddenGemsExtremaTotals(
                    cadenceRidesCount = cursor.getInt(cursor.getColumnIndexOrThrow("cadence_cnt")),
                    totalRevolutions = cursor.getDouble(cursor.getColumnIndexOrThrow("total_revs")).toLong(),
                    hrWorkoutsCount = cursor.getInt(cursor.getColumnIndexOrThrow("hr_cnt")),
                    totalHeartbeats = cursor.getDouble(cursor.getColumnIndexOrThrow("total_beats")).toLong(),
                    powerWorkoutsCount = cursor.getInt(cursor.getColumnIndexOrThrow("pwr_cnt")),
                    totalMechanicalKj = cursor.getDouble(cursor.getColumnIndexOrThrow("sum_kj"))
                )
            } else {
                HiddenGemsExtremaTotals()
            }
        }
    }
}

private fun buildHiddenGemsExtremaSql(
    whereSqlJoined: String,
    sportFilter: SportingSportFilter
): String {
    val includeCadence = sportFilter != SportingSportFilter.RUNNING
    val cadGuard = if (sportFilter == SportingSportFilter.ALL) "w.${WorkoutSummaries.B_SPORT} = 'BIKE' AND " else ""
    val st = "e.${WorkoutSummaries.SENSOR_TYPE}"
    val et = "e.${WorkoutSummaries.EXTREMA_TYPE}"
    val v = "e.${WorkoutSummaries.VALUE}"
    val cadCond = "${cadGuard}$st = '${SensorType.CADENCE.name}' AND $et = '${ExtremaType.AVG.name}' " +
        "AND $v > 0 AND $v <= $MAX_CADENCE_RPM"
    val hasCadExpr = if (includeCadence) "MAX(CASE WHEN $cadCond THEN 1 ELSE 0 END)" else "0"
    val cadRevsExpr = if (includeCadence) {
        "IFNULL(SUM(CASE WHEN $cadCond THEN $v * " +
            "(w.${WorkoutSummaries.TIME_ACTIVE_s} / $SECONDS_PER_MINUTE) ELSE 0.0 END), 0.0)"
    } else {
        "0.0"
    }
    val hrCond = "$st = '${SensorType.HR.name}' AND $et = '${ExtremaType.AVG.name}' " +
        "AND $v >= $MIN_HR_BPM AND $v <= $MAX_HR_BPM"
    val sensorTypesIn = "'${SensorType.CADENCE.name}', '${SensorType.HR.name}', " +
        "'${SensorType.WORK_KJ.name}', '${SensorType.POWER.name}'"
    val joinCond = "w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID}"
    return """
        SELECT
            IFNULL(SUM(has_cad), 0) AS cadence_cnt, IFNULL(SUM(cad_revs), 0.0) AS total_revs,
            IFNULL(SUM(has_hr), 0) AS hr_cnt, IFNULL(SUM(hr_beats), 0.0) AS total_beats,
            IFNULL(SUM(CASE WHEN workout_kj IS NOT NULL AND workout_kj > 0 THEN 1 ELSE 0 END), 0) AS pwr_cnt,
            IFNULL(SUM(CASE WHEN workout_kj IS NOT NULL AND workout_kj > 0 THEN workout_kj ELSE 0.0 END), 0.0) AS sum_kj
        FROM (
            SELECT
                w.${WorkoutSummaries.C_ID}, $hasCadExpr AS has_cad, $cadRevsExpr AS cad_revs,
                MAX(CASE WHEN $hrCond THEN 1 ELSE 0 END) AS has_hr,
                IFNULL(SUM(CASE WHEN $hrCond
                                THEN $v * (w.${WorkoutSummaries.TIME_ACTIVE_s} / $SECONDS_PER_MINUTE)
                                ELSE 0.0 END), 0.0) AS hr_beats,
                COALESCE(
                    MAX(CASE WHEN $st = '${SensorType.WORK_KJ.name}' AND $et IN ('END', 'AVG', 'MAX') THEN $v END),
                    MAX(CASE WHEN $st = '${SensorType.POWER.name}' AND $et = '${ExtremaType.AVG.name}'
                             AND $v > 0 AND $v <= $MAX_POWER_WATTS
                             THEN ($v * w.${WorkoutSummaries.TIME_ACTIVE_s} / $REPO_METERS_PER_KM) END)
                ) AS workout_kj
            FROM ${WorkoutSummaries.TABLE} w
            INNER JOIN ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e ON $joinCond
            WHERE $whereSqlJoined AND $st IN ($sensorTypesIn)
            GROUP BY w.${WorkoutSummaries.C_ID}
        )
    """.trimIndent()
}

internal fun queryMonthlyDistanceKm(
    db: SQLiteDatabase,
    filter: InsightQueryFilter
): List<Double> {
    val query = """
        SELECT CAST(strftime('%m', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS mo,
               IFNULL(SUM(${WorkoutSummaries.DISTANCE_TOTAL_m}), 0.0) AS sum_dist
        FROM ${WorkoutSummaries.TABLE}
        WHERE ${filter.whereSql} AND ${WorkoutSummaries.TIME_START} IS NOT NULL
        GROUP BY mo
    """.trimIndent()
    return runRecoverableSql(emptyList()) {
        db.rawQuery(query, filter.argsArray).use { cursor -> readMonthlyDistanceCursor(cursor) }
    }
}

private fun readMonthlyDistanceCursor(cursor: Cursor): List<Double> {
    val buckets = DoubleArray(MONTHS_IN_YEAR)
    var hasAny = false
    val moIdx = cursor.getColumnIndex("mo")
    val distIdx = cursor.getColumnIndex("sum_dist")
    if (moIdx < 0 || distIdx < 0) return emptyList()
    while (cursor.moveToNext()) {
        if (cursor.isNull(moIdx)) continue
        val month = cursor.getInt(moIdx)
        val distKm = cursor.getDouble(distIdx) / REPO_METERS_PER_KM
        if (month in 1..MONTHS_IN_YEAR && distKm > 0.0) {
            buckets[month - 1] = distKm
            hasAny = true
        }
    }
    return if (hasAny) buckets.toList() else emptyList()
}

internal fun buildInsightQuerySchema(): InsightQuerySchema = InsightQuerySchema(
    table = WorkoutSummaries.TABLE,
    idCol = WorkoutSummaries.C_ID,
    nameCol = WorkoutSummaries.WORKOUT_NAME,
    sportCol = WorkoutSummaries.B_SPORT,
    timeStartCol = WorkoutSummaries.TIME_START,
    distanceCol = WorkoutSummaries.DISTANCE_TOTAL_m,
    activeTimeCol = WorkoutSummaries.TIME_ACTIVE_s,
    ascendingCol = WorkoutSummaries.ASCENDING,
    raceCol = WorkoutSummaries.RACE,
    epicCol = WorkoutSummaries.EPIC,
    commuteCol = WorkoutSummaries.COMMUTE,
    equipmentIdCol = WorkoutSummaries.EQUIPMENT_ID,
    clusterIdCol = WorkoutSummaries.CLUSTER_ID,
    descriptionCol = WorkoutSummaries.DESCRIPTION,
    goalCol = WorkoutSummaries.GOAL,
    finishedCol = WorkoutSummaries.FINISHED,
    boundMinLatCol = WorkoutSummaries.BOUND_MIN_LAT,
    boundMinLngCol = WorkoutSummaries.BOUND_MIN_LNG,
    boundMaxLatCol = WorkoutSummaries.BOUND_MAX_LAT,
    boundMaxLngCol = WorkoutSummaries.BOUND_MAX_LNG,
    extremaTable = WorkoutSummaries.TABLE_EXTREMA_VALUES,
    extremaWorkoutIdCol = WorkoutSummaries.WORKOUT_ID,
    extremaSensorTypeCol = WorkoutSummaries.SENSOR_TYPE,
    extremaTypeCol = WorkoutSummaries.EXTREMA_TYPE,
    extremaValueCol = WorkoutSummaries.VALUE,
    photosTable = WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
    photoIdCol = WorkoutSummaries.C_ID,
    photoWorkoutIdCol = WorkoutSummaries.WORKOUT_ID,
    photoFilePathCol = WorkoutSummaries.PHOTO_FILE_PATH,
    photoTakenAtCol = WorkoutSummaries.PHOTO_TAKEN_AT_MS,
    photoCaptionCol = WorkoutSummaries.PHOTO_CAPTION
)

internal fun buildBadgeQuerySchema(): WorkoutSummaryQuerySchema = WorkoutSummaryQuerySchema(
    table = WorkoutSummaries.TABLE,
    idCol = WorkoutSummaries.C_ID,
    nameCol = WorkoutSummaries.WORKOUT_NAME,
    sportCol = WorkoutSummaries.B_SPORT,
    timeStartCol = WorkoutSummaries.TIME_START,
    distanceCol = WorkoutSummaries.DISTANCE_TOTAL_m,
    ascendingCol = WorkoutSummaries.ASCENDING,
    raceCol = WorkoutSummaries.RACE,
    epicCol = WorkoutSummaries.EPIC
)

internal fun createUtcDbDateFormat(): SimpleDateFormat =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

private fun formatDbDate(
    rawDate: String?,
    dbDateFormat: SimpleDateFormat,
    displayDateFormat: SimpleDateFormat
): String? {
    if (rawDate.isNullOrBlank()) return null
    return try {
        dbDateFormat.parse(rawDate)?.let { displayDateFormat.format(it) } ?: rawDate
    } catch (_: ParseException) {
        rawDate
    }
}

private fun formatMilestoneDistance(
    distanceMeters: Double,
    decimals: Int,
    isImperial: Boolean,
    locale: Locale
): String = DistanceFormatter().formatWithPrecision(
    meters = distanceMeters,
    decimals = decimals,
    unit = if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC,
    locale = locale
)

private fun formatMilestoneElevation(
    elevationMeters: Int,
    isImperial: Boolean,
    locale: Locale
): String = AltitudeFormatter().formatWholeWithUnits(
    meters = elevationMeters.toDouble(),
    unit = if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC,
    locale = locale
)

private fun safeGetString(context: Context, resId: Int, fallback: String): String = try {
    context.getString(resId)
} catch (_: Resources.NotFoundException) {
    fallback
} catch (_: RuntimeException) {
    fallback
}
