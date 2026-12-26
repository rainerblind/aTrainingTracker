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
import android.database.sqlite.SQLiteException
import com.atrainingtracker.trainingtracker.database.RaceResultsSchema
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val QUERY_METERS_PER_KM = 1000.0
private const val QUERY_DAYS_PER_WEEK = 7L
private const val QUERY_PERCENT_SCALE = 100.0
private const val RANK_TIER_OVERALL_PODIUM = 0
private const val RANK_TIER_AG_PODIUM = 1
private const val RANK_TIER_TOP_TEN = 2
private const val RANK_PERCENTILE_SCALE = 1000

/**
 * Schema column names supplied by [SportingJourneyRepository] so [SportingJourneyBadgeQueries]
 * stays decoupled from raw `*DatabaseManager` singletons (`REQ-PRO-050.1`).
 */
internal data class WorkoutSummaryQuerySchema(
    val table: String,
    val idCol: String,
    val nameCol: String,
    val sportCol: String,
    val timeStartCol: String,
    val distanceCol: String,
    val ascendingCol: String,
    val raceCol: String,
    val epicCol: String
)

internal data class BikeBadgeStats(
    val bikeWorkoutsCount: Int = 0,
    val longestBikeKm: Double = 0.0,
    val longestBikeWorkoutId: Long? = null,
    val longestBikeName: String? = null
)

internal data class RunBadgeStats(
    val runWorkoutsCount: Int = 0,
    val longestRunKm: Double = 0.0,
    val longestRunWorkoutId: Long? = null,
    val longestRunName: String? = null
)

internal data class RaceBadgeStats(
    val raceCount: Int = 0,
    val latestRaceWorkoutId: Long? = null,
    val latestRaceName: String? = null,
    val podiumOrTopTenCount: Int = 0,
    val bestPodiumWorkoutId: Long? = null,
    val bestPodiumName: String? = null,
    val bestPodiumPlacement: PodiumPlacement? = null
)

internal data class EpicBadgeStats(
    val epicCount: Int = 0,
    val standoutEpicWorkoutId: Long? = null,
    val standoutEpicName: String? = null,
    val standoutEpicDistanceKm: Double = 0.0
)

private data class LongestSportWorkout(
    val workoutId: Long?,
    val name: String?,
    val distanceKm: Double
)

private data class PodiumCandidate(
    val workoutId: Long,
    val name: String,
    val placement: PodiumPlacement,
    val tier: Int,
    val score: Int
)

/**
 * Read-only SQLite queries powering sport-adaptive, consistency streak, and Races & Epics
 * trophy evaluation (`REQ-SPT-003`, `ATT-9841`). Zero schema migrations.
 */
internal object SportingJourneyBadgeQueries {

    fun queryBikeBadgeStats(
        db: SQLiteDatabase,
        schema: WorkoutSummaryQuerySchema,
        whereSql: String,
        argsArray: Array<String>?,
        sportFilter: SportingSportFilter
    ): BikeBadgeStats {
        if (sportFilter == SportingSportFilter.RUNNING) return BikeBadgeStats()
        val bikeCondition = if (sportFilter == SportingSportFilter.CYCLING) {
            whereSql
        } else {
            "$whereSql AND ${schema.sportCol} = 'BIKE'"
        }
        val countQuery = "SELECT COUNT(*) AS bike_cnt FROM ${schema.table} WHERE $bikeCondition"
        val bikeCount = querySingleIntSafe(db, countQuery, argsArray, "bike_cnt")
        return if (bikeCount <= 0) {
            BikeBadgeStats()
        } else {
            val longest = queryLongestSportWorkout(db, schema, bikeCondition, argsArray)
            BikeBadgeStats(
                bikeWorkoutsCount = bikeCount,
                longestBikeKm = longest.distanceKm,
                longestBikeWorkoutId = longest.workoutId,
                longestBikeName = longest.name
            )
        }
    }

    fun queryRunBadgeStats(
        db: SQLiteDatabase,
        schema: WorkoutSummaryQuerySchema,
        whereSql: String,
        argsArray: Array<String>?,
        sportFilter: SportingSportFilter
    ): RunBadgeStats {
        if (sportFilter == SportingSportFilter.CYCLING) return RunBadgeStats()
        val runCondition = if (sportFilter == SportingSportFilter.RUNNING) {
            whereSql
        } else {
            "$whereSql AND ${schema.sportCol} = 'RUN'"
        }
        val countQuery = "SELECT COUNT(*) AS run_cnt FROM ${schema.table} WHERE $runCondition"
        val runCount = querySingleIntSafe(db, countQuery, argsArray, "run_cnt")
        return if (runCount <= 0) {
            RunBadgeStats()
        } else {
            val longest = queryLongestSportWorkout(db, schema, runCondition, argsArray)
            RunBadgeStats(
                runWorkoutsCount = runCount,
                longestRunKm = longest.distanceKm,
                longestRunWorkoutId = longest.workoutId,
                longestRunName = longest.name
            )
        }
    }

    private fun queryLongestSportWorkout(
        db: SQLiteDatabase,
        schema: WorkoutSummaryQuerySchema,
        sportCondition: String,
        argsArray: Array<String>?
    ): LongestSportWorkout {
        val longestQuery = """
            SELECT ${schema.idCol}, ${schema.nameCol}, ${schema.distanceCol}
            FROM ${schema.table}
            WHERE $sportCondition
            ORDER BY ${schema.distanceCol} DESC
            LIMIT 1
        """.trimIndent()
        return runRecoverableSql(LongestSportWorkout(workoutId = null, name = null, distanceKm = 0.0)) {
            db.rawQuery(longestQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    LongestSportWorkout(
                        workoutId = cursor.getLong(cursor.getColumnIndexOrThrow(schema.idCol)),
                        name = cursor.getString(cursor.getColumnIndexOrThrow(schema.nameCol)),
                        distanceKm = cursor.getDouble(cursor.getColumnIndexOrThrow(schema.distanceCol)) /
                            QUERY_METERS_PER_KM
                    )
                } else {
                    LongestSportWorkout(workoutId = null, name = null, distanceKm = 0.0)
                }
            }
        }
    }

    /**
     * Computes the longest consecutive active ISO week streak from pre-fetched [localDates],
     * eliminating duplicate `SELECT DISTINCT date(...)` scans (`REQ-SPT-010.3`).
     */
    fun computeLongestActiveWeekStreak(localDates: Collection<LocalDate>): Int {
        val weeks = localDates.map { date -> date.with(DayOfWeek.MONDAY).toEpochDay() / QUERY_DAYS_PER_WEEK }
        return SportingJourneyCalculator.calculateLongestConsecutiveWeeks(weeks)
    }

    fun queryLongestActiveWeekStreak(
        db: SQLiteDatabase,
        schema: WorkoutSummaryQuerySchema,
        whereSql: String,
        argsArray: Array<String>?
    ): Int {
        val query = """
            SELECT DISTINCT date(${schema.timeStartCol}, 'localtime') AS local_day
            FROM ${schema.table}
            WHERE $whereSql AND ${schema.timeStartCol} IS NOT NULL
            ORDER BY local_day ASC
        """.trimIndent()
        val weeks = runRecoverableSql(emptyList()) {
            db.rawQuery(query, argsArray).use { cursor -> readEpochWeeks(cursor) }
        }
        return SportingJourneyCalculator.calculateLongestConsecutiveWeeks(weeks)
    }

    private fun readEpochWeeks(cursor: Cursor): List<Long> {
        val weeks = mutableListOf<Long>()
        val idx = cursor.getColumnIndex("local_day")
        if (idx < 0) return weeks
        while (cursor.moveToNext()) {
            val dayStr = if (!cursor.isNull(idx)) cursor.getString(idx) else null
            parseMondayEpochWeek(dayStr)?.let { weeks.add(it) }
        }
        return weeks
    }

    fun queryRaceBadgeStats(
        db: SQLiteDatabase,
        schema: WorkoutSummaryQuerySchema,
        whereSqlJoined: String,
        whereSql: String,
        argsArray: Array<String>?
    ): RaceBadgeStats {
        val joinedQuery = """
            SELECT w.${schema.idCol} AS w_id,
                   w.${schema.nameCol} AS w_name,
                   r.${RaceResultsSchema.EVENT_NAME} AS r_event,
                   r.${RaceResultsSchema.PLACE_OVERALL} AS p_ovr,
                   r.${RaceResultsSchema.TOTAL_FINISHERS} AS t_fin,
                   r.${RaceResultsSchema.PLACE_AGE_GROUP} AS p_ag,
                   r.${RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS} AS t_ag
            FROM ${schema.table} w
            LEFT JOIN ${RaceResultsSchema.TABLE} r ON r.${RaceResultsSchema.WORKOUT_ID} = w.${schema.idCol}
            WHERE $whereSqlJoined AND (w.${schema.raceCol} = 1 OR r.${RaceResultsSchema.C_ID} IS NOT NULL)
            ORDER BY w.${schema.timeStartCol} DESC
        """.trimIndent()
        return try {
            db.rawQuery(joinedQuery, argsArray).use { cursor -> parseRaceBadgeCursor(cursor) }
        } catch (_: SQLiteException) {
            queryTaggedRacesFallback(db, schema, whereSql, argsArray)
        } catch (_: IllegalArgumentException) {
            queryTaggedRacesFallback(db, schema, whereSql, argsArray)
        }
    }

    fun queryEpicBadgeStats(
        db: SQLiteDatabase,
        schema: WorkoutSummaryQuerySchema,
        whereSql: String,
        argsArray: Array<String>?
    ): EpicBadgeStats {
        val epicWhere = "$whereSql AND ${schema.epicCol} = 1"
        val epicCount = querySingleIntSafe(
            db,
            "SELECT COUNT(*) AS epic_cnt FROM ${schema.table} WHERE $epicWhere",
            argsArray,
            "epic_cnt"
        )
        if (epicCount <= 0) return EpicBadgeStats()
        val bestQuery = """
            SELECT ${schema.idCol}, ${schema.nameCol}, ${schema.distanceCol}
            FROM ${schema.table}
            WHERE $epicWhere
            ORDER BY ${schema.distanceCol} DESC,
                     ${schema.ascendingCol} DESC,
                     ${schema.timeStartCol} DESC
            LIMIT 1
        """.trimIndent()
        val standout = runRecoverableSql(LongestSportWorkout(null, null, 0.0)) {
            db.rawQuery(bestQuery, argsArray).use { cursor ->
                if (cursor.moveToFirst()) {
                    LongestSportWorkout(
                        workoutId = cursor.getLong(cursor.getColumnIndexOrThrow(schema.idCol)),
                        name = cursor.getString(cursor.getColumnIndexOrThrow(schema.nameCol)),
                        distanceKm = cursor.getDouble(cursor.getColumnIndexOrThrow(schema.distanceCol)) /
                            QUERY_METERS_PER_KM
                    )
                } else {
                    LongestSportWorkout(null, null, 0.0)
                }
            }
        }
        return EpicBadgeStats(
            epicCount = epicCount,
            standoutEpicWorkoutId = standout.workoutId,
            standoutEpicName = standout.name,
            standoutEpicDistanceKm = standout.distanceKm
        )
    }

    private fun parseRaceBadgeCursor(cursor: Cursor): RaceBadgeStats {
        var raceCount = 0
        var latestRaceId: Long? = null
        var latestRaceName: String? = null
        var podiumCount = 0
        var bestPodium: PodiumCandidate? = null

        val seenWorkoutIds = mutableSetOf<Long>()
        val wIdIdx = cursor.getColumnIndexOrThrow("w_id")
        val wNameIdx = cursor.getColumnIndexOrThrow("w_name")
        val rEventIdx = cursor.getColumnIndexOrThrow("r_event")
        val pOvrIdx = cursor.getColumnIndexOrThrow("p_ovr")
        val tFinIdx = cursor.getColumnIndexOrThrow("t_fin")
        val pAgIdx = cursor.getColumnIndexOrThrow("p_ag")
        val tAgIdx = cursor.getColumnIndexOrThrow("t_ag")

        while (cursor.moveToNext()) {
            val wId = cursor.getLong(wIdIdx)
            val eventName = getNullableString(cursor, rEventIdx)?.takeIf { it.isNotBlank() }
                ?: getNullableString(cursor, wNameIdx).orEmpty()
            if (seenWorkoutIds.add(wId)) {
                raceCount++
                if (latestRaceId == null) {
                    latestRaceId = wId
                    latestRaceName = eventName
                }
            }
            val candidate = evaluatePodiumCandidate(
                workoutId = wId,
                name = eventName,
                placeOverall = getNullableInt(cursor, pOvrIdx),
                totalFinishers = getNullableInt(cursor, tFinIdx),
                placeAgeGroup = getNullableInt(cursor, pAgIdx),
                totalAgeGroup = getNullableInt(cursor, tAgIdx)
            )
            if (candidate != null) {
                podiumCount++
                if (bestPodium == null || isBetterPodium(candidate, bestPodium)) {
                    bestPodium = candidate
                }
            }
        }
        return RaceBadgeStats(
            raceCount = raceCount,
            latestRaceWorkoutId = latestRaceId,
            latestRaceName = latestRaceName,
            podiumOrTopTenCount = podiumCount,
            bestPodiumWorkoutId = bestPodium?.workoutId,
            bestPodiumName = bestPodium?.name,
            bestPodiumPlacement = bestPodium?.placement
        )
    }

    private fun evaluatePodiumCandidate(
        workoutId: Long,
        name: String,
        placeOverall: Int?,
        totalFinishers: Int?,
        placeAgeGroup: Int?,
        totalAgeGroup: Int?
    ): PodiumCandidate? = when {
        SportingJourneyCalculator.isPodiumPlace(placeOverall) -> PodiumCandidate(
            workoutId = workoutId,
            name = name,
            placement = PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, placeOverall!!),
            tier = RANK_TIER_OVERALL_PODIUM,
            score = placeOverall
        )
        SportingJourneyCalculator.isPodiumPlace(placeAgeGroup) -> PodiumCandidate(
            workoutId = workoutId,
            name = name,
            placement = PodiumPlacement(PodiumPlacementKind.AGE_GROUP_PODIUM, placeAgeGroup!!),
            tier = RANK_TIER_AG_PODIUM,
            score = placeAgeGroup
        )
        SportingJourneyCalculator.isTopTenPercentPlacement(placeOverall, totalFinishers) -> {
            val ratio = (placeOverall!!.toDouble() / totalFinishers!!.toDouble())
            val pct = ceil(ratio * QUERY_PERCENT_SCALE).toInt().coerceAtLeast(1)
            PodiumCandidate(
                workoutId = workoutId,
                name = name,
                placement = PodiumPlacement(PodiumPlacementKind.OVERALL_TOP_TEN_PERCENT, pct),
                tier = RANK_TIER_TOP_TEN,
                score = (ratio * RANK_PERCENTILE_SCALE).roundToInt()
            )
        }
        SportingJourneyCalculator.isTopTenPercentPlacement(placeAgeGroup, totalAgeGroup) -> {
            val ratio = (placeAgeGroup!!.toDouble() / totalAgeGroup!!.toDouble())
            val pct = ceil(ratio * QUERY_PERCENT_SCALE).toInt().coerceAtLeast(1)
            PodiumCandidate(
                workoutId = workoutId,
                name = name,
                placement = PodiumPlacement(PodiumPlacementKind.AGE_GROUP_TOP_TEN_PERCENT, pct),
                tier = RANK_TIER_TOP_TEN,
                score = (ratio * RANK_PERCENTILE_SCALE).roundToInt()
            )
        }
        else -> null
    }

    private fun isBetterPodium(candidate: PodiumCandidate, currentBest: PodiumCandidate): Boolean =
        candidate.tier < currentBest.tier ||
            (candidate.tier == currentBest.tier && candidate.score < currentBest.score)

    private fun queryTaggedRacesFallback(
        db: SQLiteDatabase,
        schema: WorkoutSummaryQuerySchema,
        whereSql: String,
        argsArray: Array<String>?
    ): RaceBadgeStats {
        val fallbackQuery = """
            SELECT ${schema.idCol}, ${schema.nameCol}
            FROM ${schema.table}
            WHERE $whereSql AND ${schema.raceCol} = 1
            ORDER BY ${schema.timeStartCol} DESC
        """.trimIndent()
        return runRecoverableSql(RaceBadgeStats()) {
            db.rawQuery(fallbackQuery, argsArray).use { cursor -> readTaggedRacesCursor(cursor, schema) }
        }
    }

    private fun readTaggedRacesCursor(cursor: Cursor, schema: WorkoutSummaryQuerySchema): RaceBadgeStats {
        var count = 0
        var latestId: Long? = null
        var latestName: String? = null
        val idIdx = cursor.getColumnIndexOrThrow(schema.idCol)
        val nameIdx = cursor.getColumnIndexOrThrow(schema.nameCol)
        while (cursor.moveToNext()) {
            count++
            if (latestId == null) {
                latestId = cursor.getLong(idIdx)
                latestName = getNullableString(cursor, nameIdx)
            }
        }
        return RaceBadgeStats(
            raceCount = count,
            latestRaceWorkoutId = latestId,
            latestRaceName = latestName
        )
    }

    private fun parseMondayEpochWeek(dayStr: String?): Long? {
        if (dayStr.isNullOrBlank()) return null
        return try {
            val date = LocalDate.parse(dayStr)
            date.with(DayOfWeek.MONDAY).toEpochDay() / QUERY_DAYS_PER_WEEK
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun querySingleIntSafe(
        db: SQLiteDatabase,
        query: String,
        argsArray: Array<String>?,
        columnName: String
    ): Int = runRecoverableSql(0) {
        db.rawQuery(query, argsArray).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(cursor.getColumnIndexOrThrow(columnName)) else 0
        }
    }

    private fun getNullableInt(cursor: Cursor, idx: Int): Int? =
        if (idx >= 0 && !cursor.isNull(idx)) cursor.getInt(idx) else null

    private fun getNullableString(cursor: Cursor, idx: Int): String? =
        if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
}
