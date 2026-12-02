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
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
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
    private val localeProvider: () -> Locale = { Locale.getDefault() }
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

        // 8. Achievement Trophies (Deterministic evaluation)
        val achievements = mutableListOf<SportingAchievement>()

        // Badge 1: Century Rider (>= 100 km)
        val centuryUnlocked = longestWorkoutKm >= 100.0
        achievements.add(
            SportingAchievement(
                id = "century_rider",
                emoji = "🌲",
                name = safeGetString(R.string.sporting_journey_badge_century_title, "Century Rider"),
                subtitle = safeGetString(R.string.sporting_journey_badge_century_sub, "100 km Max Single Workout"),
                isUnlocked = centuryUnlocked,
                storyTitle = safeGetString(R.string.sporting_journey_badge_century_story_title, "Century Milestone"),
                storyText = if (centuryUnlocked) {
                    safeGetString(
                        R.string.sporting_journey_badge_century_story_text,
                        longestWorkoutName ?: "",
                        longestWorkoutKm,
                        fallback = "Completed %s (%.1f km)."
                    )
                } else safeGetString(R.string.sporting_journey_locked_hint, "Keep training to unlock!"),
                workoutId = if (centuryUnlocked) longestWorkoutId else null
            )
        )

        // Badge 2: Everest Club (>= 8,848 m)
        val everestUnlocked = totalElevationM >= 8848
        achievements.add(
            SportingAchievement(
                id = "everest_club",
                emoji = "🏔️",
                name = safeGetString(R.string.sporting_journey_badge_everest_title, "Mount Everest Club"),
                subtitle = safeGetString(R.string.sporting_journey_badge_everest_sub, "8,848 m Elevation Gain"),
                isUnlocked = everestUnlocked,
                storyTitle = safeGetString(R.string.sporting_journey_badge_everest_story_title, "Summit Ascent"),
                storyText = if (everestUnlocked) {
                    safeGetString(
                        R.string.sporting_journey_badge_everest_story_text,
                        String.format(locale, "%,d", totalElevationM),
                        everestMultiplier,
                        fallback = "Climbed %s m (%.2f× Mt. Everest)."
                    )
                } else safeGetString(R.string.sporting_journey_locked_hint, "Keep training to unlock!")
            )
        )

        // Badge 3: Dawn Patrol (< 07:00 launches >= 1)
        val dawnUnlocked = earlyMorningStarts >= 1
        achievements.add(
            SportingAchievement(
                id = "dawn_patrol",
                emoji = "🌅",
                name = safeGetString(R.string.sporting_journey_badge_dawn_title, "Dawn Patrol"),
                subtitle = safeGetString(R.string.sporting_journey_badge_dawn_sub, "Early Morning Starts"),
                isUnlocked = dawnUnlocked,
                storyTitle = safeGetString(R.string.sporting_journey_badge_dawn_story_title, "Early Riser"),
                storyText = if (dawnUnlocked) {
                    safeGetString(
                        R.string.sporting_journey_badge_dawn_story_text,
                        earlyMorningStarts,
                        fallback = "%d launches before 07:00."
                    )
                } else safeGetString(R.string.sporting_journey_locked_hint, "Keep training to unlock!")
            )
        )

        // Badge 4: Million Cranks (>= 1,000,000 pedal revolutions)
        val cranksUnlocked = totalRevolutions >= 1_000_000L
        achievements.add(
            SportingAchievement(
                id = "million_cranks",
                emoji = "⚙️",
                name = safeGetString(R.string.sporting_journey_badge_cranks_title, "Million Cranks"),
                subtitle = safeGetString(R.string.sporting_journey_badge_cranks_sub, "1,000,000 Revolutions"),
                isUnlocked = cranksUnlocked,
                storyTitle = safeGetString(R.string.sporting_journey_badge_cranks_story_title, "Pedal Power"),
                storyText = if (cranksUnlocked) {
                    safeGetString(R.string.sporting_journey_badge_cranks_story_text, "Turned the pedals over 1 million times.")
                } else safeGetString(R.string.sporting_journey_locked_hint, "Keep training to unlock!")
            )
        )

        // Badge 5: ANT+ & BLE Pioneer (>= 365 days of history)
        val pioneerUnlocked = daysSinceFirst >= 365
        achievements.add(
            SportingAchievement(
                id = "pioneer_athlete",
                emoji = "📡",
                name = safeGetString(R.string.sporting_journey_badge_pioneer_title, "Pioneer Athlete"),
                subtitle = safeGetString(R.string.sporting_journey_badge_pioneer_sub, "Longtime Supporter"),
                isUnlocked = pioneerUnlocked,
                storyTitle = safeGetString(R.string.sporting_journey_badge_pioneer_story_title, "Long-term History"),
                storyText = if (pioneerUnlocked) {
                    safeGetString(R.string.sporting_journey_badge_pioneer_story_text, daysSinceFirst, fallback = "Training with aTrainingTracker for %d days.")
                } else safeGetString(R.string.sporting_journey_locked_hint, "Keep training to unlock!")
            )
        )

        // Badge 6: Local Legend (recurring clusters >= 5 or ritual count >= 10)
        val legendUnlocked = recurringRoutesCount >= 5 || ritualCount >= 10
        achievements.add(
            SportingAchievement(
                id = "local_legend",
                emoji = "🔁",
                name = safeGetString(R.string.sporting_journey_badge_legend_title, "Local Legend"),
                subtitle = safeGetString(R.string.sporting_journey_badge_legend_sub, "Signature Routes"),
                isUnlocked = legendUnlocked,
                storyTitle = safeGetString(R.string.sporting_journey_badge_legend_story_title, "Route Master"),
                storyText = if (legendUnlocked) {
                    safeGetString(R.string.sporting_journey_badge_legend_story_text, ritualCount, fallback = "Conquered %d signature loops.")
                } else safeGetString(R.string.sporting_journey_locked_hint, "Keep training to unlock!")
            )
        )

        // Badge 7: Human Power Plant (>= 60 kWh or >= 216,000 kJ)
        val powerPlantUnlocked = mechanicalKwh >= 60.0 || totalMechanicalKj >= 216_000.0
        achievements.add(
            SportingAchievement(
                id = "human_power_plant",
                emoji = "⚡",
                name = safeGetString(R.string.sporting_journey_badge_powerplant_title, "Human Power Plant"),
                subtitle = safeGetString(R.string.sporting_journey_badge_powerplant_sub, "60 kWh Output"),
                isUnlocked = powerPlantUnlocked,
                storyTitle = safeGetString(R.string.sporting_journey_badge_powerplant_story_title, "Watt Machine"),
                storyText = if (powerPlantUnlocked) {
                    safeGetString(
                        R.string.sporting_journey_badge_powerplant_story_text,
                        mechanicalKwh,
                        String.format(locale, "%,.0f", totalMechanicalKj),
                        fallback = "Generated %.1f kWh (%s kJ)."
                    )
                } else safeGetString(R.string.sporting_journey_locked_hint, "Keep training to unlock!")
            )
        )

        // Badge 8: Half-Way Around the World (>= 20,037.5 km)
        val worldUnlocked = totalDistanceKm >= 20_037.5
        achievements.add(
            SportingAchievement(
                id = "half_way_world",
                emoji = "🌍",
                name = safeGetString(R.string.sporting_journey_badge_world_title, "Half-Way Around the World"),
                subtitle = safeGetString(R.string.sporting_journey_badge_world_sub, "20,037 km Milestone"),
                isUnlocked = worldUnlocked,
                storyTitle = safeGetString(R.string.sporting_journey_badge_world_story_title, "Global Milestone"),
                storyText = if (worldUnlocked) {
                    safeGetString(
                        R.string.sporting_journey_badge_world_story_text,
                        String.format(locale, "%,.0f", totalDistanceKm),
                        fallback = "Covered %s km around the globe."
                    )
                } else safeGetString(R.string.sporting_journey_locked_hint, "Keep training to unlock!")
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

    private fun safeGetString(resId: Int, vararg formatArgs: Any, fallback: String): String {
        return try {
            context.getString(resId, *formatArgs)
        } catch (_: Throwable) {
            try {
                String.format(fallback, *formatArgs)
            } catch (_: Throwable) {
                fallback
            }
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
