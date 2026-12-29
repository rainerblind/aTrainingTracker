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

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ClimbsDbHelper
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/**
 * Offline SQLite repository aggregating athlete retrospective data for "The Trophy Vault" (REQ-SPT-002).
 *
 * Executes strictly on [Dispatchers.IO] against existing `WorkoutSummaries` and `ExtremumValues` tables
 * with zero schema modifications.
 */
class SportingJourneyRepository internal constructor(
    private val context: Context,
    private val dbManager: WorkoutSummariesDatabaseManager = WorkoutSummariesDatabaseManager.getInstance(context),
    private val isImperialProvider: () -> Boolean = {
        try {
            TrainingApplication.getUnit() == MyUnits.IMPERIAL
        } catch (_: Throwable) {
            false
        }
    },
    private val localeProvider: () -> Locale = { Locale.getDefault() },
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    private val photoFileExists: (String) -> Boolean = { path ->
        File(path).let { it.exists() && it.isFile && it.length() > 0L }
    }
) {

    companion object {
        private const val METERS_PER_KM = 1000.0
        private const val EARLY_MORNING_HOUR_CUTOFF = 7

        @Volatile
        private var instance: SportingJourneyRepository? = null

        fun getInstance(context: Context): SportingJourneyRepository {
            return instance ?: synchronized(this) {
                instance ?: SportingJourneyRepository(context.applicationContext).also { instance = it }
            }
        }

        fun resetForTesting(repository: SportingJourneyRepository? = null) {
            synchronized(this) {
                instance = repository
            }
        }
    }

    /**
     * Loads the distinct calendar years available in [WorkoutSummaries] on [Dispatchers.IO].
     */
    suspend fun getAvailableYears(): List<Int> = withContext(Dispatchers.IO) {
        val years = mutableListOf<Int>()
        val db = try { dbManager.database } catch (_: Throwable) { return@withContext emptyList() }
        if (!db.isOpen) return@withContext emptyList()

        val query = """
            SELECT DISTINCT CAST(strftime('%Y', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS yr
            FROM ${WorkoutSummaries.TABLE}
            WHERE ${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} IS NOT NULL
            ORDER BY yr DESC
        """.trimIndent()

        try {
            db.rawQuery(query, null).use { cursor ->
                val yrIdx = cursor.getColumnIndex("yr")
                while (cursor.moveToNext()) {
                    if (yrIdx >= 0 && !cursor.isNull(yrIdx)) {
                        val year = cursor.getInt(yrIdx)
                        if (year > 1990) {
                            years.add(year)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // Safe fallback
        }
        years
    }

    /**
     * Loads complete retrospective journey data for the given [horizon] and [sportFilter].
     */
    suspend fun loadJourneyData(
        horizon: SportingHorizon = SportingHorizon.AllTime,
        sportFilter: SportingSportFilter = SportingSportFilter.ALL
    ): SportingJourneyData = withContext(Dispatchers.IO) {
        val db = try { dbManager.database } catch (_: Throwable) {
            return@withContext SportingJourneyData(horizon = horizon, sportFilter = sportFilter)
        }
        if (!db.isOpen) {
            return@withContext SportingJourneyData(horizon = horizon, sportFilter = sportFilter)
        }

        val availableYears = getAvailableYears()

        // 1. Build SQL where filter fragments
        val whereClauses = mutableListOf("${WorkoutSummaries.FINISHED} = 1")
        val whereClausesJoined = mutableListOf("w.${WorkoutSummaries.FINISHED} = 1")
        val selectionArgs = mutableListOf<String>()

        when (sportFilter) {
            SportingSportFilter.ALL -> {
                // Include all sports: no filter on B_SPORT
            }
            SportingSportFilter.CYCLING -> {
                whereClauses.add("${WorkoutSummaries.B_SPORT} = 'BIKE'")
                whereClausesJoined.add("w.${WorkoutSummaries.B_SPORT} = 'BIKE'")
            }
            SportingSportFilter.RUNNING -> {
                whereClauses.add("${WorkoutSummaries.B_SPORT} = 'RUN'")
                whereClausesJoined.add("w.${WorkoutSummaries.B_SPORT} = 'RUN'")
            }
        }

        when (horizon) {
            is SportingHorizon.AllTime -> {
                // No year filtering
            }
            is SportingHorizon.Year -> {
                whereClauses.add("CAST(strftime('%Y', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) = ?")
                whereClausesJoined.add("CAST(strftime('%Y', w.${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) = ?")
                selectionArgs.add(horizon.year.toString())
            }
        }

        val whereSql = whereClauses.joinToString(" AND ")
        val whereSqlJoined = whereClausesJoined.joinToString(" AND ")
        val argsArray = if (selectionArgs.isEmpty()) null else selectionArgs.toTypedArray()

        // 2. Query Hero Totals and high-level milestones
        var totalWorkouts = 0
        var totalDistanceM = 0.0
        var totalActiveS = 0L
        var totalElevationM = 0
        var firstWorkoutDateStr: String? = null
        var maxDistanceM = 0.0
        var maxElevationM = 0

        val heroQuery = """
            SELECT
                COUNT(*) AS total_count,
                IFNULL(SUM(${WorkoutSummaries.DISTANCE_TOTAL_m}), 0.0) AS sum_dist,
                IFNULL(SUM(${WorkoutSummaries.TIME_ACTIVE_s}), 0) AS sum_active_s,
                IFNULL(SUM(${WorkoutSummaries.ASCENDING}), 0) AS sum_elevation,
                MIN(${WorkoutSummaries.TIME_START}) AS first_time,
                MAX(${WorkoutSummaries.DISTANCE_TOTAL_m}) AS max_dist,
                MAX(${WorkoutSummaries.ASCENDING}) AS max_elev
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql
        """.trimIndent()

        try {
            db.rawQuery(heroQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    totalWorkouts = cursor.getInt(cursor.getColumnIndexOrThrow("total_count"))
                    totalDistanceM = cursor.getDouble(cursor.getColumnIndexOrThrow("sum_dist"))
                    totalActiveS = cursor.getLong(cursor.getColumnIndexOrThrow("sum_active_s"))
                    totalElevationM = cursor.getInt(cursor.getColumnIndexOrThrow("sum_elevation"))
                    firstWorkoutDateStr = cursor.getString(cursor.getColumnIndexOrThrow("first_time"))
                    maxDistanceM = cursor.getDouble(cursor.getColumnIndexOrThrow("max_dist"))
                    maxElevationM = cursor.getInt(cursor.getColumnIndexOrThrow("max_elev"))
                }
            }
        } catch (_: Throwable) {}

        // Recurring route cluster math: count only recurring clusters with repeat visits (COUNT(*) >= 3)
        var recurringRoutesCount = 0
        var ritualCount = 0
        val recurringQuery = """
            SELECT
                COUNT(*) AS recurring_cluster_count,
                IFNULL(SUM(cluster_workouts), 0) AS recurring_workouts_count
            FROM (
                SELECT ${WorkoutSummaries.CLUSTER_ID}, COUNT(*) AS cluster_workouts
                FROM ${WorkoutSummaries.TABLE}
                WHERE $whereSql AND ${WorkoutSummaries.CLUSTER_ID} > 0
                GROUP BY ${WorkoutSummaries.CLUSTER_ID}
                HAVING COUNT(*) >= 3
            )
        """.trimIndent()

        try {
            db.rawQuery(recurringQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    recurringRoutesCount = cursor.getInt(cursor.getColumnIndexOrThrow("recurring_cluster_count"))
                    ritualCount = cursor.getInt(cursor.getColumnIndexOrThrow("recurring_workouts_count"))
                }
            }
        } catch (_: Throwable) {}

        val explorerCount = (totalWorkouts - ritualCount).coerceAtLeast(0)

        val totalDistanceKm = totalDistanceM / 1000.0
        val totalActiveHours = totalActiveS.toDouble() / 3600.0
        val equatorPct = SportingJourneyCalculator.calculateEquatorPercentage(totalDistanceKm)
        val everestMultiplier = SportingJourneyCalculator.calculateEverestMultiplier(totalElevationM.toDouble())
        val nonstopDays = SportingJourneyCalculator.calculateNonstopDays(totalActiveHours)

        val heroTotals = SportingHeroTotals(
            totalDistanceKm = totalDistanceKm,
            equatorPercentage = equatorPct,
            totalWorkouts = totalWorkouts,
            totalActiveHours = totalActiveHours,
            nonstopDays = nonstopDays,
            totalElevationM = totalElevationM,
            everestMultiplier = everestMultiplier,
            favoriteRoutesCount = recurringRoutesCount
        )

        // 3. Hidden Gems: Cadence (suppressed on Running; bike-only for ALL)
        var cadenceRidesCount = 0
        var totalRevolutions = 0L

        if (sportFilter != SportingSportFilter.RUNNING) {
            val cadenceSportCondition = if (sportFilter == SportingSportFilter.ALL) {
                " AND w.${WorkoutSummaries.B_SPORT} = 'BIKE'"
            } else ""

            val cadenceQuery = """
                SELECT
                    COUNT(DISTINCT w.${WorkoutSummaries.C_ID}) AS cadence_cnt,
                    IFNULL(SUM(e.${WorkoutSummaries.VALUE} * (w.${WorkoutSummaries.TIME_ACTIVE_s} / 60.0)), 0.0) AS total_revs
                FROM ${WorkoutSummaries.TABLE} w
                INNER JOIN ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID}
                WHERE $whereSqlJoined$cadenceSportCondition
                  AND e.${WorkoutSummaries.SENSOR_TYPE} = '${SensorType.CADENCE.name}'
                  AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.AVG.name}'
                  AND e.${WorkoutSummaries.VALUE} > 0 AND e.${WorkoutSummaries.VALUE} <= 250
            """.trimIndent()

            try {
                db.rawQuery(cadenceQuery, argsArray).use { cursor ->
                    if (cursor.moveToFirst()) {
                        cadenceRidesCount = cursor.getInt(cursor.getColumnIndexOrThrow("cadence_cnt"))
                        totalRevolutions = cursor.getDouble(cursor.getColumnIndexOrThrow("total_revs")).toLong()
                    }
                }
            } catch (_: Throwable) {}
        }

        // 4. Hidden Gems: Heart Rate
        var hrWorkoutsCount = 0
        var totalHeartbeats = 0L
        val hrQuery = """
            SELECT
                COUNT(DISTINCT w.${WorkoutSummaries.C_ID}) AS hr_cnt,
                IFNULL(SUM(e.${WorkoutSummaries.VALUE} * (w.${WorkoutSummaries.TIME_ACTIVE_s} / 60.0)), 0.0) AS total_beats
            FROM ${WorkoutSummaries.TABLE} w
            INNER JOIN ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID}
            WHERE $whereSqlJoined
              AND e.${WorkoutSummaries.SENSOR_TYPE} = '${SensorType.HR.name}'
              AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.AVG.name}'
              AND e.${WorkoutSummaries.VALUE} >= 30 AND e.${WorkoutSummaries.VALUE} <= 240
        """.trimIndent()

        try {
            db.rawQuery(hrQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    hrWorkoutsCount = cursor.getInt(cursor.getColumnIndexOrThrow("hr_cnt"))
                    totalHeartbeats = cursor.getDouble(cursor.getColumnIndexOrThrow("total_beats")).toLong()
                }
            }
        } catch (_: Throwable) {}

        // 5. Hidden Gems: Mechanical Work / Power
        var powerWorkoutsCount = 0
        var totalMechanicalKj = 0.0
        val powerSubquery = """
            SELECT
                COUNT(*) AS pwr_cnt,
                IFNULL(SUM(workout_kj), 0.0) AS sum_kj
            FROM (
                SELECT
                    w.${WorkoutSummaries.C_ID},
                    COALESCE(
                        MAX(CASE WHEN e.${WorkoutSummaries.SENSOR_TYPE} = '${SensorType.WORK_KJ.name}' AND e.${WorkoutSummaries.EXTREMA_TYPE} IN ('END', 'AVG', 'MAX') THEN e.${WorkoutSummaries.VALUE} END),
                        MAX(CASE WHEN e.${WorkoutSummaries.SENSOR_TYPE} = '${SensorType.POWER.name}' AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.AVG.name}' AND e.${WorkoutSummaries.VALUE} > 0 AND e.${WorkoutSummaries.VALUE} <= 2000 THEN (e.${WorkoutSummaries.VALUE} * w.${WorkoutSummaries.TIME_ACTIVE_s} / 1000.0) END)
                    ) AS workout_kj
                FROM ${WorkoutSummaries.TABLE} w
                INNER JOIN ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID}
                WHERE $whereSqlJoined
                GROUP BY w.${WorkoutSummaries.C_ID}
                HAVING workout_kj IS NOT NULL AND workout_kj > 0
            )
        """.trimIndent()

        try {
            db.rawQuery(powerSubquery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    powerWorkoutsCount = cursor.getInt(cursor.getColumnIndexOrThrow("pwr_cnt"))
                    totalMechanicalKj = cursor.getDouble(cursor.getColumnIndexOrThrow("sum_kj"))
                }
            }
        } catch (_: Throwable) {}

        val mechanicalKwh = SportingJourneyCalculator.calculateKwhFromKj(totalMechanicalKj)
        val ebikeKm = SportingJourneyCalculator.calculateEbikeKm(mechanicalKwh)
        val espressos = SportingJourneyCalculator.calculateEspressoCount(mechanicalKwh)
        val phoneCharges = SportingJourneyCalculator.calculateSmartphoneCharges(mechanicalKwh)

        // 6. Circadian Launch Window & Day of Week
        var mostActiveHour: Int? = null
        val hourQuery = """
            SELECT CAST(strftime('%H', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS hr_start, COUNT(*) AS cnt
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
            GROUP BY hr_start
            ORDER BY cnt DESC
            LIMIT 1
        """.trimIndent()

        try {
            db.rawQuery(hourQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    mostActiveHour = cursor.getInt(cursor.getColumnIndexOrThrow("hr_start"))
                }
            }
        } catch (_: Throwable) {}

        var mostActiveDow: Int? = null
        val dowQuery = """
            SELECT CAST(strftime('%w', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS dow, COUNT(*) AS cnt
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
            GROUP BY dow
            ORDER BY cnt DESC
            LIMIT 1
        """.trimIndent()

        try {
            db.rawQuery(dowQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    mostActiveDow = cursor.getInt(cursor.getColumnIndexOrThrow("dow"))
                }
            }
        } catch (_: Throwable) {}

        val earlyMorningStarts = queryEarlyMorningCount(db, whereSql, argsArray)
        val winterWorkoutsCount = queryWinterWorkoutCount(db, whereSql, argsArray)

        val ritualPct = SportingJourneyCalculator.calculateRitualPercentage(ritualCount, totalWorkouts)

        val hiddenGems = SportingHiddenGems(
            pedalRevolutions = totalRevolutions,
            cadenceTrackedRidesCount = cadenceRidesCount,
            estimatedHeartbeats = totalHeartbeats,
            hrTrackedWorkoutsCount = hrWorkoutsCount,
            mechanicalKwh = mechanicalKwh,
            mechanicalKj = totalMechanicalKj,
            powerTrackedWorkoutsCount = powerWorkoutsCount,
            ebikeKmEquivalent = ebikeKm,
            espressosEquivalent = espressos,
            phoneChargesEquivalent = phoneCharges,
            mostActiveHourStart = mostActiveHour,
            mostActiveDayOfWeek = mostActiveDow,
            ritualWorkoutsCount = ritualCount,
            explorerWorkoutsCount = explorerCount,
            ritualPercentage = ritualPct,
            recurringRoutesCount = recurringRoutesCount
        )

        // 7. Milestones (REQ-SPT-005.5: Locale.getDefault() and MyUnits.IMPERIAL parity)
        val isImperial = isImperialProvider()
        val locale = localeProvider()
        val milestones = mutableListOf<SportingMilestone>()

        // Date parsing helper
        val dbDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val displayDateFormat = SimpleDateFormat("d MMM yyyy", locale)

        // Evaluate lifetime history (MIN(timeStart)) globally across all database records
        var globalFirstWorkoutDateStr: String? = null
        val globalLifetimeQuery = """
            SELECT MIN(${WorkoutSummaries.TIME_START}) AS global_first_time
            FROM ${WorkoutSummaries.TABLE}
            WHERE ${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} IS NOT NULL
        """.trimIndent()

        try {
            db.rawQuery(globalLifetimeQuery, null).use { cursor ->
                if (cursor.moveToFirst()) {
                    globalFirstWorkoutDateStr = cursor.getString(cursor.getColumnIndexOrThrow("global_first_time"))
                }
            }
        } catch (_: Throwable) {}

        var firstWorkoutDateFormatted: String? = null
        var daysSinceFirst = 0L

        val lifetimeDateStr = globalFirstWorkoutDateStr ?: firstWorkoutDateStr
        if (!lifetimeDateStr.isNullOrBlank()) {
            try {
                val parsedDate = dbDateFormat.parse(lifetimeDateStr)
                if (parsedDate != null) {
                    firstWorkoutDateFormatted = displayDateFormat.format(parsedDate)
                    val diffMs = System.currentTimeMillis() - parsedDate.time
                    daysSinceFirst = TimeUnit.MILLISECONDS.toDays(diffMs).coerceAtLeast(1)
                }
            } catch (_: Throwable) {
                firstWorkoutDateFormatted = lifetimeDateStr
            }
        }

        // Milestone 1: First Recorded Workout
        val firstWorkoutQuery = """
            SELECT ${WorkoutSummaries.C_ID}, ${WorkoutSummaries.WORKOUT_NAME}, ${WorkoutSummaries.TIME_START}, ${WorkoutSummaries.DISTANCE_TOTAL_m}
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
            ORDER BY ${WorkoutSummaries.TIME_START} ASC
            LIMIT 1
        """.trimIndent()

        try {
            db.rawQuery(firstWorkoutQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    val wId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
                    val distMeters = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m))
                    val rawStart = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START))
                    val formattedStart = formatDbDate(rawStart, dbDateFormat, displayDateFormat)
                        ?: firstWorkoutDateFormatted.orEmpty()
                    milestones.add(
                        SportingMilestone(
                            id = "first_workout",
                            emoji = "🌱",
                            title = safeGetString(R.string.sporting_journey_milestone_first_title, "First Recorded Workout"),
                            subtitle = formattedStart,
                            value = formatMilestoneDistance(
                                distanceMeters = distMeters,
                                decimals = 1,
                                isImperial = isImperial,
                                locale = locale
                            ),
                            workoutId = wId
                        )
                    )
                }
            }
        } catch (_: Throwable) {}

        // Milestone 2: Longest Single Workout
        var longestWorkoutId: Long? = null
        var longestWorkoutKm = 0.0
        var longestWorkoutName: String? = null
        val longestQuery = """
            SELECT ${WorkoutSummaries.C_ID}, ${WorkoutSummaries.WORKOUT_NAME}, ${WorkoutSummaries.DISTANCE_TOTAL_m}, ${WorkoutSummaries.TIME_START}
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql
            ORDER BY ${WorkoutSummaries.DISTANCE_TOTAL_m} DESC
            LIMIT 1
        """.trimIndent()

        try {
            db.rawQuery(longestQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    longestWorkoutId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
                    val longestDistMeters = cursor.getDouble(
                        cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m)
                    )
                    longestWorkoutKm = longestDistMeters / METERS_PER_KM
                    longestWorkoutName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME))
                    val dateStr = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START))
                    val formattedStart = formatDbDate(dateStr, dbDateFormat, displayDateFormat).orEmpty()
                    val subtitle = longestWorkoutName?.takeIf { it.isNotBlank() } ?: formattedStart
                    milestones.add(
                        SportingMilestone(
                            id = "longest_workout",
                            emoji = "🏆",
                            title = safeGetString(R.string.sporting_journey_milestone_longest_title, "Longest Single Workout"),
                            subtitle = subtitle,
                            value = formatMilestoneDistance(
                                distanceMeters = longestDistMeters,
                                decimals = 1,
                                isImperial = isImperial,
                                locale = locale
                            ),
                            workoutId = longestWorkoutId
                        )
                    )
                }
            }
        } catch (_: Throwable) {}

        // Milestone 3: Highest Single Climb
        var highestClimbWorkoutId: Long? = null
        var highestClimbM = 0
        var highestClimbName: String? = null
        val climbQuery = """
            SELECT ${WorkoutSummaries.C_ID}, ${WorkoutSummaries.WORKOUT_NAME}, ${WorkoutSummaries.ASCENDING}, ${WorkoutSummaries.TIME_START}
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql
            ORDER BY ${WorkoutSummaries.ASCENDING} DESC
            LIMIT 1
        """.trimIndent()

        try {
            db.rawQuery(climbQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    highestClimbWorkoutId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
                    highestClimbM = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.ASCENDING))
                    highestClimbName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME))
                    val dateStr = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START))
                    val formattedStart = formatDbDate(dateStr, dbDateFormat, displayDateFormat).orEmpty()
                    val subtitle = highestClimbName?.takeIf { it.isNotBlank() } ?: formattedStart
                    milestones.add(
                        SportingMilestone(
                            id = "highest_climb",
                            emoji = "⛰️",
                            title = safeGetString(R.string.sporting_journey_milestone_climb_title, "Highest Single Climb"),
                            subtitle = subtitle,
                            value = formatMilestoneElevation(highestClimbM, isImperial = isImperial, locale = locale),
                            workoutId = highestClimbWorkoutId
                        )
                    )
                }
            }
        } catch (_: Throwable) {}

        // Milestone 4: Busiest Month
        val monthQuery = """
            SELECT strftime('%Y-%m', ${WorkoutSummaries.TIME_START}, 'localtime') AS ym, COUNT(*) AS cnt, SUM(${WorkoutSummaries.DISTANCE_TOTAL_m}) AS dist_m
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
            GROUP BY ym
            ORDER BY cnt DESC
            LIMIT 1
        """.trimIndent()

        try {
            db.rawQuery(monthQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    val ym = cursor.getString(cursor.getColumnIndexOrThrow("ym"))
                    val cnt = cursor.getInt(cursor.getColumnIndexOrThrow("cnt"))
                    val distMeters = cursor.getDouble(cursor.getColumnIndexOrThrow("dist_m"))
                    milestones.add(
                        SportingMilestone(
                            id = "busiest_month",
                            emoji = "🔥",
                            title = safeGetString(R.string.sporting_journey_milestone_active_month_title, "Most Active Month"),
                            subtitle = "$ym ($cnt ${
                                safeGetString(R.string.sporting_journey_hero_workouts_label, "workouts")
                                    .lowercase(locale)
                            })",
                            value = formatMilestoneDistance(
                                distanceMeters = distMeters,
                                decimals = 0,
                                isImperial = isImperial,
                                locale = locale
                            )
                        )
                    )
                }
            }
        } catch (_: Throwable) {}

        // 8. Achievement Trophies (Sport-adaptive, progress rings, and Races & Epics — REQ-SPT-003, ATT-9841)
        val badgeSchema = WorkoutSummaryQuerySchema(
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
        val bikeStats = SportingJourneyBadgeQueries.queryBikeBadgeStats(
            db,
            badgeSchema,
            whereSql,
            argsArray,
            sportFilter
        )
        val runStats = SportingJourneyBadgeQueries.queryRunBadgeStats(db, badgeSchema, whereSql, argsArray, sportFilter)
        val longestStreakWeeks = SportingJourneyBadgeQueries.queryLongestActiveWeekStreak(
            db,
            badgeSchema,
            whereSql,
            argsArray
        )
        val raceStats = SportingJourneyBadgeQueries.queryRaceBadgeStats(
            db,
            badgeSchema,
            whereSqlJoined,
            whereSql,
            argsArray
        )
        val epicStats = SportingJourneyBadgeQueries.queryEpicBadgeStats(db, badgeSchema, whereSql, argsArray)
        val achievements = SportingJourneyBadgeCatalog.buildAchievements(
            context = context,
            input = BadgeEvaluationInput(
                sportFilter = sportFilter,
                totalDistanceKm = totalDistanceKm,
                totalElevationM = totalElevationM,
                everestMultiplier = everestMultiplier,
                earlyMorningStarts = earlyMorningStarts,
                totalRevolutions = totalRevolutions,
                daysSinceFirst = daysSinceFirst,
                recurringRoutesCount = recurringRoutesCount,
                ritualCount = ritualCount,
                mechanicalKwh = mechanicalKwh,
                totalMechanicalKj = totalMechanicalKj,
                bikeStats = bikeStats,
                runStats = runStats,
                longestStreakWeeks = longestStreakWeeks,
                raceStats = raceStats,
                epicStats = epicStats,
                isImperial = isImperial,
                locale = locale
            )
        )

        val athleteArchetype = SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = totalWorkouts,
                totalDistanceKm = totalDistanceKm,
                totalElevationM = totalElevationM,
                earlyMorningWorkoutsCount = earlyMorningStarts,
                winterWorkoutsCount = winterWorkoutsCount,
                ritualPercentage = ritualPct,
                longestWorkoutKm = longestWorkoutKm,
                mechanicalKwh = mechanicalKwh,
                powerTrackedWorkoutsCount = powerWorkoutsCount
            )
        )

        val monthlyDistanceKm = queryMonthlyDistanceKm(db, whereSql, argsArray)
        val insightFilter = InsightQueryFilter(
            horizon = horizon,
            sportFilter = sportFilter,
            whereSql = whereSql,
            whereSqlJoined = whereSqlJoined,
            argsArray = argsArray
        )
        val visualCharts = loadVisualCharts(
            db = db,
            filter = insightFilter,
            totalElevationM = totalElevationM,
            locale = locale
        )
        val personalInsights = loadPersonalInsights(
            context = context,
            db = db,
            filter = insightFilter,
            totalWorkouts = totalWorkouts,
            locale = locale,
            today = todayProvider(),
            photoFileExists = photoFileExists
        )
        val sensorTelemetry = loadSensorTelemetrySection(
            context = context,
            db = db,
            filter = insightFilter,
            totalWorkouts = totalWorkouts
        )
        val physiologyEvolution = loadPhysiologyEvolutionSection(
            context = context,
            db = db,
            filter = insightFilter,
            totalWorkouts = totalWorkouts
        )

        SportingJourneyData(
            horizon = horizon,
            sportFilter = sportFilter,
            availableYears = availableYears,
            heroTotals = heroTotals,
            athleteArchetype = athleteArchetype,
            hiddenGems = hiddenGems,
            milestones = milestones,
            achievements = achievements,
            firstWorkoutDateFormatted = firstWorkoutDateFormatted,
            daysSinceFirstWorkout = daysSinceFirst,
            athleteName = null,
            monthlyDistanceKm = monthlyDistanceKm,
            visualCharts = visualCharts,
            personalInsights = personalInsights,
            sensorTelemetry = sensorTelemetry,
            physiologyEvolution = physiologyEvolution,
            isLoading = false
        )
    }

    private fun queryEarlyMorningCount(
        db: SQLiteDatabase,
        whereSql: String,
        argsArray: Array<String>?
    ): Int {
        val earlyQuery = """
            SELECT COUNT(*) AS early_cnt
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
              AND CAST(strftime('%H', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) < $EARLY_MORNING_HOUR_CUTOFF
        """.trimIndent()
        return querySingleInt(db, earlyQuery, argsArray, "early_cnt")
    }

    private fun queryWinterWorkoutCount(
        db: SQLiteDatabase,
        whereSql: String,
        argsArray: Array<String>?
    ): Int {
        val winterQuery = """
            SELECT COUNT(*) AS winter_cnt
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
              AND strftime('%m', ${WorkoutSummaries.TIME_START}, 'localtime') IN ('11', '12', '01', '02', '03')
        """.trimIndent()
        return querySingleInt(db, winterQuery, argsArray, "winter_cnt")
    }

    private fun querySingleInt(
        db: SQLiteDatabase,
        query: String,
        argsArray: Array<String>?,
        columnName: String
    ): Int {
        var result = 0
        try {
            db.rawQuery(query, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    result = cursor.getInt(cursor.getColumnIndexOrThrow(columnName))
                }
            }
        } catch (_: Throwable) {
            result = 0
        }
        return result
    }

    private fun formatDbDate(
        rawDate: String?,
        dbDateFormat: SimpleDateFormat,
        displayDateFormat: SimpleDateFormat
    ): String? {
        if (rawDate.isNullOrBlank()) return null
        return try {
            dbDateFormat.parse(rawDate)?.let { displayDateFormat.format(it) } ?: rawDate
        } catch (_: Throwable) {
            rawDate
        }
    }

    private fun formatMilestoneDistance(
        distanceMeters: Double,
        decimals: Int,
        isImperial: Boolean,
        locale: Locale
    ): String {
        val pattern = if (decimals <= 0) "%,.0f" else "%,.${decimals}f"
        val value = if (isImperial) {
            distanceMeters / BANALService.METER_PER_MILE
        } else {
            distanceMeters / METERS_PER_KM
        }
        val unit = if (isImperial) "mi" else "km"
        return "${String.format(locale, pattern, value)} $unit"
    }

    private fun formatMilestoneElevation(
        elevationMeters: Int,
        isImperial: Boolean,
        locale: Locale
    ): String {
        val value = if (isImperial) {
            (elevationMeters / BANALService.METER_PER_FOOT).roundToLong()
        } else {
            elevationMeters.toLong()
        }
        val unit = if (isImperial) "ft" else "m"
        return "${String.format(locale, "%,d", value)} $unit"
    }

    private fun safeGetString(resId: Int, fallback: String): String {
        return try {
            context.getString(resId)
        } catch (_: Throwable) {
            fallback
        }
    }
}

private const val MONTHS_IN_YEAR = 12
private const val REPO_METERS_PER_KM = 1000.0

private fun queryMonthlyDistanceKm(
    db: SQLiteDatabase,
    whereSql: String,
    argsArray: Array<String>?
): List<Double> {
    val query = """
        SELECT CAST(strftime('%m', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS mo,
               IFNULL(SUM(${WorkoutSummaries.DISTANCE_TOTAL_m}), 0.0) AS sum_dist
        FROM ${WorkoutSummaries.TABLE}
        WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
        GROUP BY mo
    """.trimIndent()
    return try {
        db.rawQuery(query, argsArray).use { cursor -> readMonthlyDistanceCursor(cursor) }
    } catch (_: Throwable) {
        emptyList()
    }
}

private fun readMonthlyDistanceCursor(cursor: android.database.Cursor): List<Double> {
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

private fun buildInsightQuerySchema(): InsightQuerySchema = InsightQuerySchema(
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

private fun loadVisualCharts(
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    totalElevationM: Int,
    locale: Locale
): SportingVisualChartsData {
    val schema = buildInsightQuerySchema()
    val circadian = SportingJourneyChartQueries.queryCircadianDistribution(db, schema, filter)
    val rhythm = SportingJourneyChartQueries.queryRhythmSeries(db, schema, filter)
    val highestAlt = if (totalElevationM > 0) {
        SportingJourneyChartQueries.queryHighestAltitudePoint(db, schema, filter, locale)
    } else {
        null
    }
    val elevation = SportingJourneyCalculator.buildElevationProfileData(
        totalElevationM = totalElevationM,
        highestAltitudePoint = highestAlt
    )
    return SportingVisualChartsData(
        circadian = circadian,
        rhythm = rhythm,
        elevation = elevation
    )
}

private fun loadPersonalInsights(
    context: Context,
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    totalWorkouts: Int,
    locale: Locale,
    today: LocalDate,
    photoFileExists: (String) -> Boolean
): SportingPersonalInsights {
    val schema = buildInsightQuerySchema()
    val equipmentById = loadEquipmentMetaMap(context)
    val clusterMetaById = loadClusterMetaMap(context)
    val envelopes = SportingJourneySpatialQueries.queryWorkoutEnvelopes(db, schema, filter)

    return SportingPersonalInsights(
        racesAndEpics = SportingJourneyInsightQueries.queryRaceAndEpicSpotlight(
            db = db,
            schema = schema,
            filter = filter,
            locale = locale,
            photoFileExists = photoFileExists
        ),
        streaks = SportingJourneyInsightQueries.queryConsistencyStreaks(
            db = db,
            schema = schema,
            filter = filter,
            today = today
        ),
        gearCompanion = SportingJourneyInsightQueries.queryGearCompanion(
            db = db,
            schema = schema,
            filter = filter,
            equipmentLookup = { id -> equipmentById[id] }
        ),
        commuteImpact = SportingJourneyInsightQueries.queryCommuteImpact(db, schema, filter),
        climbsSummary = SportingJourneySpatialQueries.buildClimbsSummary(
            allClimbs = loadCategorizedClimbsMeta(context),
            envelopes = envelopes,
            filter = filter,
            totalWorkouts = totalWorkouts
        ),
        temperatureExtremes = SportingJourneyInsightQueries.queryTemperatureExtremes(db, schema, filter, locale),
        geographicFootprint = SportingJourneySpatialQueries.buildGeographicFootprint(
            db = db,
            schema = schema,
            filter = filter,
            envelopes = envelopes,
            knownLocations = loadKnownLocationsMeta(context),
            clusterLookup = { clusterId -> clusterMetaById[clusterId] },
            totalWorkouts = totalWorkouts
        ),
        photoMemories = SportingJourneyInsightQueries.queryPhotoMemories(
            db = db,
            schema = schema,
            filter = filter,
            locale = locale,
            photoFileExists = photoFileExists
        )
    )
}

private fun loadEquipmentMetaMap(context: Context): Map<Long, EquipmentMeta> = try {
    EquipmentDbHelper.getInstance(context)
        .getEquipmentItems(false)
        .associate { item ->
            item.id to EquipmentMeta(
                id = item.id,
                name = item.name.orEmpty(),
                sportType = item.sportType?.name
            )
        }
} catch (_: Throwable) {
    emptyMap()
}

private fun loadCategorizedClimbsMeta(context: Context): List<ClimbMeta> = try {
    val climbsDb = ClimbsDatabaseManager.getInstance(context).database
    if (!climbsDb.isOpen) {
        emptyList()
    } else {
        readCategorizedClimbsFromDb(climbsDb)
    }
} catch (_: Throwable) {
    emptyList()
}

private fun readCategorizedClimbsFromDb(climbsDb: SQLiteDatabase): List<ClimbMeta> {
    val columns = arrayOf(
        ClimbsDbHelper.COLUMN_NAME,
        ClimbsDbHelper.COLUMN_CATEGORY,
        ClimbsDbHelper.COLUMN_START_LAT,
        ClimbsDbHelper.COLUMN_START_LNG,
        ClimbsDbHelper.COLUMN_END_LAT,
        ClimbsDbHelper.COLUMN_END_LNG,
        ClimbsDbHelper.COLUMN_DISTANCE_M,
        ClimbsDbHelper.COLUMN_ELEVATION_GAIN_M,
        ClimbsDbHelper.COLUMN_AVG_GRADE
    )
    val result = mutableListOf<ClimbMeta>()
    climbsDb.query(
        ClimbsDbHelper.TABLE_CLIMBS,
        columns,
        null,
        null,
        null,
        null,
        null
    ).use { cursor ->
        val nameIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_NAME)
        val catIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_CATEGORY)
        val sLatIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_START_LAT)
        val sLngIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_START_LNG)
        val eLatIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_END_LAT)
        val eLngIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_END_LNG)
        val distIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_DISTANCE_M)
        val gainIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_ELEVATION_GAIN_M)
        val gradeIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_AVG_GRADE)
        while (cursor.moveToNext()) {
            val category = ClimbCategory.fromCode(cursor.getString(catIdx).orEmpty())
            if (category == ClimbCategory.UNCATEGORIZED) continue
            result.add(
                ClimbMeta(
                    name = cursor.getString(nameIdx).orEmpty(),
                    category = category,
                    startLat = cursor.getDouble(sLatIdx),
                    startLng = cursor.getDouble(sLngIdx),
                    endLat = cursor.getDouble(eLatIdx),
                    endLng = cursor.getDouble(eLngIdx),
                    distanceMeters = cursor.getDouble(distIdx),
                    elevationGainMeters = cursor.getDouble(gainIdx),
                    avgGradePercent = cursor.getDouble(gradeIdx)
                )
            )
        }
    }
    return result
}

private fun loadKnownLocationsMeta(context: Context): List<KnownLocationMeta> = try {
    KnownLocationsDatabaseManager.getInstance(context)
        .allLocations
        .map { loc ->
            KnownLocationMeta(
                name = loc.name.orEmpty(),
                latitude = loc.latLng.latitude,
                longitude = loc.latLng.longitude,
                radiusMeters = loc.radius,
                hitCount = loc.hitCount,
                isHome = loc.isHome
            )
        }
} catch (_: Throwable) {
    emptyList()
}

private fun loadClusterMetaMap(context: Context): Map<Long, ClusterMeta> = try {
    WorkoutClusterDatabaseManager.getInstance(context)
        .getAllClusters()
        .associate { cluster ->
            cluster.id to ClusterMeta(
                id = cluster.id,
                name = cluster.name,
                refDistanceMeters = cluster.refDistance
            )
        }
} catch (_: Throwable) {
    emptyMap()
}

private fun loadSensorTelemetrySection(
    context: Context,
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    totalWorkouts: Int
): SportingSensorTelemetry {
    if (totalWorkouts <= 0) return SportingSensorTelemetry()
    val schema = buildInsightQuerySchema()
    val filteredIds = SportingJourneyTelemetryQueries.queryFilteredWorkoutIds(db, schema, filter)
    val deviceMeta = loadDeviceProtocolMetaMap(context)
    val activeLinks = loadActiveDeviceLinks(context, filteredIds)
    return SportingJourneyTelemetryQueries.loadSensorTelemetry(
        db = db,
        schema = schema,
        filter = filter,
        totalWorkouts = totalWorkouts,
        filteredWorkoutIds = filteredIds,
        activeDeviceLinks = activeLinks,
        deviceMetaById = deviceMeta
    )
}

private fun loadPhysiologyEvolutionSection(
    context: Context,
    db: SQLiteDatabase,
    filter: InsightQueryFilter,
    totalWorkouts: Int
): SportingPhysiologyEvolution {
    if (totalWorkouts <= 0) return SportingPhysiologyEvolution()
    val schema = buildInsightQuerySchema()
    val hrvSamples = loadHrvReadinessSamples(context)
    return SportingJourneyTelemetryQueries.loadPhysiologyEvolution(
        db = db,
        schema = schema,
        filter = filter,
        speedAvgCol = WorkoutSummaries.SPEED_AVERAGE_mps,
        totalWorkouts = totalWorkouts,
        hrvSamples = hrvSamples
    )
}

private fun loadDeviceProtocolMetaMap(context: Context): Map<Long, DeviceProtocolMeta> = try {
    val nonTelemetryTypes = setOf(
        DeviceType.DUMMY,
        DeviceType.ALL,
        DeviceType.CLOCK,
        DeviceType.BATTERY,
        DeviceType.SENSOR_MANAGER
    )
    DevicesDatabaseManager.getInstance(context)
        .allDevicesForCache
        .mapNotNull { device ->
            val bucket = when (device.protocol) {
                Protocol.ANT_PLUS -> SensorProtocolBucket.ANT_PLUS
                Protocol.BLUETOOTH_LE -> SensorProtocolBucket.BLUETOOTH_LE
                Protocol.SMARTPHONE -> if (device.type !in nonTelemetryTypes) {
                    SensorProtocolBucket.ATT_FUSED
                } else {
                    null
                }
                else -> null
            }
            bucket?.let { device.id to DeviceProtocolMeta(device.id, it) }
        }
        .toMap()
} catch (_: Throwable) {
    emptyMap()
}

private fun loadActiveDeviceLinks(
    context: Context,
    filteredWorkoutIds: Set<Long>
): List<ActiveDeviceLink> {
    if (filteredWorkoutIds.isEmpty()) return emptyList()
    return try {
        val activeDb = ActiveDevicesDbHelper.getInstance(context).readableDatabase
        if (!activeDb.isOpen) {
            emptyList()
        } else {
            val query = "SELECT ${ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID}, " +
                "${ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID} " +
                "FROM ${ActiveDevicesDbHelper.ActiveDevices.TABLE}"
            activeDb.rawQuery(query, null).use { cursor ->
                readFilteredActiveDeviceLinks(cursor, filteredWorkoutIds)
            }
        }
    } catch (_: Throwable) {
        emptyList()
    }
}

private fun readFilteredActiveDeviceLinks(
    cursor: android.database.Cursor,
    filteredWorkoutIds: Set<Long>
): List<ActiveDeviceLink> {
    val wIdx = cursor.getColumnIndex(ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID)
    val dIdx = cursor.getColumnIndex(ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID)
    if (wIdx < 0 || dIdx < 0) return emptyList()
    val links = mutableListOf<ActiveDeviceLink>()
    while (cursor.moveToNext()) {
        val wid = cursor.getLong(wIdx)
        if (wid in filteredWorkoutIds) {
            links.add(ActiveDeviceLink(wid, cursor.getLong(dIdx)))
        }
    }
    return links
}

private fun loadHrvReadinessSamples(context: Context): List<HrvReadinessSample> = try {
    val entries = HrvReadinessDatabaseManager.getInstance(context).getAllEntries()
    val byDate = LinkedHashMap<String, HrvReadinessSample>()
    val ordered = entries.sortedWith(
        compareBy<HrvReadinessEntry> { it.dateIso }
            .thenByDescending { it.isPrimaryForDay }
            .thenBy { it.timestampMs }
    )
    for (entry in ordered) {
        if (entry.rmssdMs == null) continue
        if (!byDate.containsKey(entry.dateIso)) {
            byDate[entry.dateIso] = HrvReadinessSample(
                dateIso = entry.dateIso,
                rmssdMs = entry.rmssdMs,
                restingHrBpm = entry.restingHrBpm,
                artifactRatePct = entry.artifactRatePct
            )
        }
    }
    byDate.values.toList()
} catch (_: Throwable) {
    emptyList()
}
