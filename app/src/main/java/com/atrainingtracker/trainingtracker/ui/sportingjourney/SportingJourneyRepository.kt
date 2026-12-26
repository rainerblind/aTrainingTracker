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
import android.content.res.Resources
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.ParseException
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Executes a recoverable SQLite or cross-DB metadata read while strictly rethrowing
 * [CancellationException] and never swallowing JVM [Error]s (`REQ-SPT-010.3`).
 */
internal inline fun <T> runRecoverableSql(fallback: T, block: () -> T): T = try {
    block()
} catch (ce: CancellationException) {
    throw ce
} catch (_: SQLiteException) {
    fallback
} catch (_: Exception) {
    fallback
}

private data class HiddenGemsExtremaTotals(
    val cadenceRidesCount: Int = 0,
    val totalRevolutions: Long = 0L,
    val hrWorkoutsCount: Int = 0,
    val totalHeartbeats: Long = 0L,
    val powerWorkoutsCount: Int = 0,
    val totalMechanicalKj: Double = 0.0
)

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
        } catch (_: RuntimeException) {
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
        ensureActive()
        val years = mutableListOf<Int>()
        val db = runRecoverableSql(null) { dbManager.database } ?: return@withContext emptyList()
        if (!db.isOpen) return@withContext emptyList()

        val query = """
            SELECT DISTINCT CAST(strftime('%Y', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS yr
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
                        if (year > 1990) {
                            years.add(year)
                        }
                    }
                }
            }
        }
        years
    }

    /**
     * Loads complete retrospective journey data for the given [horizon] and [sportFilter]
     * with cooperative `ensureActive()` cancellation checkpoints (`REQ-SPT-002`, `REQ-SPT-010.3`).
     */
    suspend fun loadJourneyData(
        horizon: SportingHorizon = SportingHorizon.AllTime,
        sportFilter: SportingSportFilter = SportingSportFilter.ALL
    ): SportingJourneyData = withContext(Dispatchers.IO) {
        ensureActive()
        val db = runRecoverableSql(null) { dbManager.database }
            ?: return@withContext SportingJourneyData(horizon = horizon, sportFilter = sportFilter)
        if (!db.isOpen) {
            return@withContext SportingJourneyData(horizon = horizon, sportFilter = sportFilter)
        }

        val availableYears = getAvailableYears()
        ensureActive()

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

        runRecoverableSql(Unit) {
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
        }
        ensureActive()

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

        runRecoverableSql(Unit) {
            db.rawQuery(recurringQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    recurringRoutesCount = cursor.getInt(cursor.getColumnIndexOrThrow("recurring_cluster_count"))
                    ritualCount = cursor.getInt(cursor.getColumnIndexOrThrow("recurring_workouts_count"))
                }
            }
        }
        ensureActive()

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

        // 3-5. Consolidated Hidden Gems scan (Cadence + HR + Mechanical Work/Power) in 1 ExtremumValues JOIN
        val extremaTotals = queryConsolidatedHiddenGemsExtrema(db, whereSqlJoined, argsArray, sportFilter)
        ensureActive()
        val cadenceRidesCount = extremaTotals.cadenceRidesCount
        val totalRevolutions = extremaTotals.totalRevolutions
        val hrWorkoutsCount = extremaTotals.hrWorkoutsCount
        val totalHeartbeats = extremaTotals.totalHeartbeats
        val powerWorkoutsCount = extremaTotals.powerWorkoutsCount
        val totalMechanicalKj = extremaTotals.totalMechanicalKj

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

        runRecoverableSql(Unit) {
            db.rawQuery(hourQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    mostActiveHour = cursor.getInt(cursor.getColumnIndexOrThrow("hr_start"))
                }
            }
        }

        var mostActiveDow: Int? = null
        val dowQuery = """
            SELECT CAST(strftime('%w', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) AS dow, COUNT(*) AS cnt
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
            GROUP BY dow
            ORDER BY cnt DESC
            LIMIT 1
        """.trimIndent()

        runRecoverableSql(Unit) {
            db.rawQuery(dowQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    mostActiveDow = cursor.getInt(cursor.getColumnIndexOrThrow("dow"))
                }
            }
        }
        ensureActive()

        val (earlyMorningStarts, winterWorkoutsCount) = queryChronotypeCounts(db, whereSql, argsArray)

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

        runRecoverableSql(Unit) {
            db.rawQuery(globalLifetimeQuery, null).use { cursor ->
                if (cursor.moveToFirst()) {
                    globalFirstWorkoutDateStr = cursor.getString(cursor.getColumnIndexOrThrow("global_first_time"))
                }
            }
        }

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
            } catch (_: ParseException) {
                firstWorkoutDateFormatted = lifetimeDateStr
            }
        }
        ensureActive()

        // Milestone 1: First Recorded Workout
        val firstWorkoutQuery = """
            SELECT ${WorkoutSummaries.C_ID}, ${WorkoutSummaries.WORKOUT_NAME}, ${WorkoutSummaries.TIME_START}, ${WorkoutSummaries.DISTANCE_TOTAL_m}
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
            ORDER BY ${WorkoutSummaries.TIME_START} ASC
            LIMIT 1
        """.trimIndent()

        runRecoverableSql(Unit) {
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
        }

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

        runRecoverableSql(Unit) {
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
        }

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

        runRecoverableSql(Unit) {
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
        }

        // Milestone 4: Busiest Month
        val monthQuery = """
            SELECT strftime('%Y-%m', ${WorkoutSummaries.TIME_START}, 'localtime') AS ym, COUNT(*) AS cnt, SUM(${WorkoutSummaries.DISTANCE_TOTAL_m}) AS dist_m
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
            GROUP BY ym
            ORDER BY cnt DESC
            LIMIT 1
        """.trimIndent()

        runRecoverableSql(Unit) {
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
        }
        ensureActive()

        // 8. Achievement Trophies (Sport-adaptive, progress rings, and Races & Epics — REQ-SPT-003, ATT-9841)
        val insightFilter = InsightQueryFilter(
            horizon = horizon,
            sportFilter = sportFilter,
            whereSql = whereSql,
            whereSqlJoined = whereSqlJoined,
            argsArray = argsArray
        )
        val insightSchema = buildInsightQuerySchema()
        val distinctActiveDates = SportingJourneyInsightQueries.queryDistinctActiveLocalDates(
            db = db,
            schema = insightSchema,
            filter = insightFilter
        )
        ensureActive()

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
            db, badgeSchema, whereSql, argsArray, sportFilter
        )
        val runStats = SportingJourneyBadgeQueries.queryRunBadgeStats(
            db, badgeSchema, whereSql, argsArray, sportFilter
        )
        val longestStreakWeeks = SportingJourneyBadgeQueries.computeLongestActiveWeekStreak(
            distinctActiveDates.orEmpty()
        )
        val raceStats = SportingJourneyBadgeQueries.queryRaceBadgeStats(
            db, badgeSchema, whereSqlJoined, whereSql, argsArray
        )
        val epicStats = SportingJourneyBadgeQueries.queryEpicBadgeStats(db, badgeSchema, whereSql, argsArray)
        ensureActive()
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
        ensureActive()
        val visualCharts = loadVisualCharts(db, insightSchema, insightFilter, totalElevationM, locale)
        ensureActive()
        val personalInsights = loadPersonalInsights(
            context, db, insightSchema, insightFilter, totalWorkouts, locale, todayProvider(), distinctActiveDates,
            photoFileExists
        )
        ensureActive()
        val sensorTelemetry = loadSensorTelemetrySection(context, db, insightSchema, insightFilter, totalWorkouts)
        ensureActive()
        val physiologyEvolution = loadPhysiologyEvolutionSection(
            context, db, insightSchema, insightFilter, totalWorkouts
        )
        ensureActive()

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

    private fun queryChronotypeCounts(
        db: SQLiteDatabase,
        whereSql: String,
        argsArray: Array<String>?
    ): Pair<Int, Int> {
        val query = """
            SELECT
                IFNULL(SUM(CASE WHEN CAST(strftime('%H', ${WorkoutSummaries.TIME_START}, 'localtime') AS INTEGER) < $EARLY_MORNING_HOUR_CUTOFF THEN 1 ELSE 0 END), 0) AS early_cnt,
                IFNULL(SUM(CASE WHEN strftime('%m', ${WorkoutSummaries.TIME_START}, 'localtime') IN ('11', '12', '01', '02', '03') THEN 1 ELSE 0 END), 0) AS winter_cnt
            FROM ${WorkoutSummaries.TABLE}
            WHERE $whereSql AND ${WorkoutSummaries.TIME_START} IS NOT NULL
        """.trimIndent()
        return runRecoverableSql(0 to 0) {
            db.rawQuery(query, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getInt(cursor.getColumnIndexOrThrow("early_cnt")) to
                        cursor.getInt(cursor.getColumnIndexOrThrow("winter_cnt"))
                } else {
                    0 to 0
                }
            }
        }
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

    private fun safeGetString(resId: Int, fallback: String): String = try {
        context.getString(resId)
    } catch (_: Resources.NotFoundException) {
        fallback
    } catch (_: RuntimeException) {
        fallback
    }
}

private const val MONTHS_IN_YEAR = 12
private const val REPO_METERS_PER_KM = 1000.0
private const val ACTIVE_DEVICES_SQL_CHUNK_SIZE = 500
private const val SECONDS_PER_MINUTE = 60.0
private const val MAX_CADENCE_RPM = 250
private const val MIN_HR_BPM = 30
private const val MAX_HR_BPM = 240
private const val MAX_POWER_WATTS = 2000

private fun queryConsolidatedHiddenGemsExtrema(
    db: SQLiteDatabase,
    whereSqlJoined: String,
    argsArray: Array<String>?,
    sportFilter: SportingSportFilter
): HiddenGemsExtremaTotals {
    val query = buildHiddenGemsExtremaSql(whereSqlJoined, sportFilter)
    return runRecoverableSql(HiddenGemsExtremaTotals()) {
        db.rawQuery(query, argsArray).use { cursor ->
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

private fun buildHiddenGemsExtremaSql(whereSqlJoined: String, sportFilter: SportingSportFilter): String {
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
    return """
        SELECT
            IFNULL(SUM(has_cad), 0) AS cadence_cnt, IFNULL(SUM(cad_revs), 0.0) AS total_revs,
            IFNULL(SUM(has_hr), 0) AS hr_cnt, IFNULL(SUM(hr_beats), 0.0) AS total_beats,
            IFNULL(SUM(CASE WHEN workout_kj IS NOT NULL AND workout_kj > 0 THEN 1 ELSE 0 END), 0) AS pwr_cnt,
            IFNULL(SUM(CASE WHEN workout_kj IS NOT NULL AND workout_kj > 0 THEN workout_kj ELSE 0.0 END), 0.0) AS sum_kj
        FROM (
            SELECT
                w.${WorkoutSummaries.C_ID}, $hasCadExpr AS has_cad, $cadRevsExpr AS cad_revs,
                MAX(CASE WHEN $st = '${SensorType.HR.name}' AND $et = '${ExtremaType.AVG.name}'
                         AND $v >= $MIN_HR_BPM AND $v <= $MAX_HR_BPM THEN 1 ELSE 0 END) AS has_hr,
                IFNULL(SUM(CASE WHEN $st = '${SensorType.HR.name}' AND $et = '${ExtremaType.AVG.name}'
                                AND $v >= $MIN_HR_BPM AND $v <= $MAX_HR_BPM
                                THEN $v * (w.${WorkoutSummaries.TIME_ACTIVE_s} / $SECONDS_PER_MINUTE) ELSE 0.0 END), 0.0) AS hr_beats,
                COALESCE(
                    MAX(CASE WHEN $st = '${SensorType.WORK_KJ.name}' AND $et IN ('END', 'AVG', 'MAX') THEN $v END),
                    MAX(CASE WHEN $st = '${SensorType.POWER.name}' AND $et = '${ExtremaType.AVG.name}'
                             AND $v > 0 AND $v <= $MAX_POWER_WATTS
                             THEN ($v * w.${WorkoutSummaries.TIME_ACTIVE_s} / $REPO_METERS_PER_KM) END)
                ) AS workout_kj
            FROM ${WorkoutSummaries.TABLE} w
            INNER JOIN ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID}
            WHERE $whereSqlJoined
              AND $st IN ('${SensorType.CADENCE.name}', '${SensorType.HR.name}', '${SensorType.WORK_KJ.name}', '${SensorType.POWER.name}')
            GROUP BY w.${WorkoutSummaries.C_ID}
        )
    """.trimIndent()
}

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
    return runRecoverableSql(emptyList()) {
        db.rawQuery(query, argsArray).use { cursor -> readMonthlyDistanceCursor(cursor) }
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

private suspend fun loadVisualCharts(
    db: SQLiteDatabase,
    schema: InsightQuerySchema,
    filter: InsightQueryFilter,
    totalElevationM: Int,
    locale: Locale
): SportingVisualChartsData {
    currentCoroutineContext().ensureActive()
    val circadian = SportingJourneyChartQueries.queryCircadianDistribution(db, schema, filter)
    currentCoroutineContext().ensureActive()
    val rhythm = SportingJourneyChartQueries.queryRhythmSeries(db, schema, filter)
    currentCoroutineContext().ensureActive()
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

@Suppress("LongParameterList")
private suspend fun loadPersonalInsights(
    context: Context,
    db: SQLiteDatabase,
    schema: InsightQuerySchema,
    filter: InsightQueryFilter,
    totalWorkouts: Int,
    locale: Locale,
    today: LocalDate,
    distinctActiveDates: List<LocalDate>?,
    photoFileExists: (String) -> Boolean
): SportingPersonalInsights {
    currentCoroutineContext().ensureActive()
    val equipmentById = loadEquipmentMetaMap(context)
    val clusterMetaById = loadClusterMetaMap(context)
    val envelopes = SportingJourneySpatialQueries.queryWorkoutEnvelopes(db, schema, filter)
    currentCoroutineContext().ensureActive()
    val racesAndEpics = SportingJourneyInsightQueries.queryRaceAndEpicSpotlight(
        db, schema, filter, locale, photoFileExists
    )
    currentCoroutineContext().ensureActive()
    val streaks = SportingJourneyInsightQueries.computeConsistencyStreaks(distinctActiveDates, today)
    val gearCompanion = SportingJourneyInsightQueries.queryGearCompanion(db, schema, filter) { equipmentById[it] }
    val commuteImpact = SportingJourneyInsightQueries.queryCommuteImpact(db, schema, filter)
    currentCoroutineContext().ensureActive()
    val climbsSummary = SportingJourneySpatialQueries.buildClimbsSummary(
        loadCategorizedClimbsMeta(context), envelopes, filter, totalWorkouts
    )
    val temperatureExtremes = SportingJourneyInsightQueries.queryTemperatureExtremes(db, schema, filter, locale)
    currentCoroutineContext().ensureActive()
    val geographicFootprint = SportingJourneySpatialQueries.buildGeographicFootprint(
        db, schema, filter, envelopes, loadKnownLocationsMeta(context), { clusterMetaById[it] }, totalWorkouts
    )
    currentCoroutineContext().ensureActive()
    val photoMemories = SportingJourneyInsightQueries.queryPhotoMemories(db, schema, filter, locale, photoFileExists)
    return SportingPersonalInsights(
        racesAndEpics, streaks, gearCompanion, commuteImpact, climbsSummary,
        temperatureExtremes, geographicFootprint, photoMemories
    )
}

private fun loadEquipmentMetaMap(context: Context): Map<Long, EquipmentMeta> = runRecoverableSql(emptyMap()) {
    EquipmentDbHelper.getInstance(context)
        .getEquipmentItems(false)
        .associate { item ->
            item.id to EquipmentMeta(
                id = item.id,
                name = item.name.orEmpty(),
                sportType = item.sportType?.name
            )
        }
}

private fun loadCategorizedClimbsMeta(context: Context): List<ClimbMeta> = runRecoverableSql(emptyList()) {
    val climbsDb = ClimbsDatabaseManager.getInstance(context).database
    if (!climbsDb.isOpen) {
        emptyList()
    } else {
        readCategorizedClimbsFromDb(climbsDb)
    }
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

private fun loadKnownLocationsMeta(context: Context): List<KnownLocationMeta> = runRecoverableSql(emptyList()) {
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
}

private fun loadClusterMetaMap(context: Context): Map<Long, ClusterMeta> = runRecoverableSql(emptyMap()) {
    WorkoutClusterDatabaseManager.getInstance(context)
        .getAllClusters()
        .associate { cluster ->
            cluster.id to ClusterMeta(
                id = cluster.id,
                name = cluster.name,
                refDistanceMeters = cluster.refDistance
            )
        }
}

private suspend fun loadSensorTelemetrySection(
    context: Context,
    db: SQLiteDatabase,
    schema: InsightQuerySchema,
    filter: InsightQueryFilter,
    totalWorkouts: Int
): SportingSensorTelemetry {
    if (totalWorkouts <= 0) return SportingSensorTelemetry()
    currentCoroutineContext().ensureActive()
    val filteredIds = SportingJourneyTelemetryQueries.queryFilteredWorkoutIds(db, schema, filter)
    currentCoroutineContext().ensureActive()
    val deviceMeta = loadDeviceProtocolMetaMap(context)
    val activeLinks = loadActiveDeviceLinks(context, filteredIds)
    currentCoroutineContext().ensureActive()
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

private suspend fun loadPhysiologyEvolutionSection(
    context: Context,
    db: SQLiteDatabase,
    schema: InsightQuerySchema,
    filter: InsightQueryFilter,
    totalWorkouts: Int
): SportingPhysiologyEvolution {
    if (totalWorkouts <= 0) return SportingPhysiologyEvolution()
    currentCoroutineContext().ensureActive()
    val hrvSamples = loadHrvReadinessSamples(context)
    currentCoroutineContext().ensureActive()
    return SportingJourneyTelemetryQueries.loadPhysiologyEvolution(
        db = db,
        schema = schema,
        filter = filter,
        speedAvgCol = WorkoutSummaries.SPEED_AVERAGE_mps,
        totalWorkouts = totalWorkouts,
        hrvSamples = hrvSamples
    )
}

private fun loadDeviceProtocolMetaMap(context: Context): Map<Long, DeviceProtocolMeta> = runRecoverableSql(emptyMap()) {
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
}

internal suspend fun loadActiveDeviceLinks(
    context: Context,
    filteredWorkoutIds: Set<Long>
): List<ActiveDeviceLink> {
    val links = mutableListOf<ActiveDeviceLink>()
    val activeDb = if (filteredWorkoutIds.isNotEmpty()) {
        runRecoverableSql(null) { ActiveDevicesDbHelper.getInstance(context).readableDatabase }
            ?.takeIf { it.isOpen }
    } else {
        null
    }
    if (activeDb != null) {
        for (chunk in filteredWorkoutIds.chunked(ACTIVE_DEVICES_SQL_CHUNK_SIZE)) {
            currentCoroutineContext().ensureActive()
            val placeholders = chunk.joinToString(",") { "?" }
            val query = "SELECT ${ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID}, " +
                "${ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID} " +
                "FROM ${ActiveDevicesDbHelper.ActiveDevices.TABLE} " +
                "WHERE ${ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID} IN ($placeholders)"
            val args = Array(chunk.size) { idx -> chunk[idx].toString() }
            runRecoverableSql(Unit) {
                activeDb.rawQuery(query, args).use { cursor -> appendActiveDeviceLinks(cursor, links) }
            }
        }
    }
    return links
}

private fun appendActiveDeviceLinks(
    cursor: android.database.Cursor,
    outLinks: MutableList<ActiveDeviceLink>
) {
    val wIdx = cursor.getColumnIndex(ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID)
    val dIdx = cursor.getColumnIndex(ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID)
    if (wIdx < 0 || dIdx < 0) return
    while (cursor.moveToNext()) {
        outLinks.add(ActiveDeviceLink(cursor.getLong(wIdx), cursor.getLong(dIdx)))
    }
}

private fun loadHrvReadinessSamples(context: Context): List<HrvReadinessSample> = runRecoverableSql(emptyList()) {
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
}
