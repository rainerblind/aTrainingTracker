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
import com.atrainingtracker.trainingtracker.database.RaceResultsSchema
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import java.text.ParseException
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val INSIGHT_METERS_PER_KM = 1000.0
private const val INSIGHT_SECONDS_PER_HOUR = 3600.0
private const val INSIGHT_PERCENT_SCALE = 100.0
private const val INSIGHT_RANK_TIER_OVERALL_PODIUM = 0
private const val INSIGHT_RANK_TIER_AG_PODIUM = 1
private const val INSIGHT_RANK_TIER_TOP_TEN = 2
private const val INSIGHT_RANK_PERCENTILE_SCALE = 1000
private const val MAX_EPIC_HIGHLIGHTS = 3
private const val MAX_PHOTO_MEMORIES = 24
private const val PHOTO_QUERY_OVERSAMPLE = 2
private const val MAX_EPIC_PHOTO_CANDIDATES = 4
private const val ISO_DATE_PREFIX_LENGTH = 10
private const val STORY_CALLOUT_MAX_CHARS = 140

/**
 * Column and table metadata supplied by [SportingJourneyRepository] so query helpers stay
 * strictly decoupled from persistence singletons (`REQ-PRO-050.1`).
 */
internal data class InsightQuerySchema(
    val table: String,
    val idCol: String,
    val nameCol: String,
    val sportCol: String,
    val timeStartCol: String,
    val distanceCol: String,
    val activeTimeCol: String,
    val ascendingCol: String,
    val raceCol: String,
    val epicCol: String,
    val commuteCol: String,
    val equipmentIdCol: String,
    val clusterIdCol: String,
    val descriptionCol: String,
    val goalCol: String,
    val finishedCol: String,
    val boundMinLatCol: String,
    val boundMinLngCol: String,
    val boundMaxLatCol: String,
    val boundMaxLngCol: String,
    val extremaTable: String,
    val extremaWorkoutIdCol: String,
    val extremaSensorTypeCol: String,
    val extremaTypeCol: String,
    val extremaValueCol: String,
    val photosTable: String,
    val photoIdCol: String,
    val photoWorkoutIdCol: String,
    val photoFilePathCol: String,
    val photoTakenAtCol: String,
    val photoCaptionCol: String
)

internal data class EquipmentMeta(
    val id: Long,
    val name: String,
    val sportType: String?
)

internal data class InsightQueryFilter(
    val horizon: SportingHorizon,
    val sportFilter: SportingSportFilter,
    val whereSql: String,
    val whereSqlJoined: String,
    val argsArray: Array<String>?
)

private data class PlacementCandidate(
    val workoutId: Long?,
    val eventName: String,
    val placement: PodiumPlacement,
    val tier: Int,
    val score: Int
)

private data class RaceResultsSnapshot(
    val racePrs: List<SportingRacePr> = emptyList(),
    val totalRacesCount: Int = 0,
    val podiumCount: Int = 0,
    val bestPlacement: PodiumPlacement? = null,
    val bestPlacementEventName: String? = null,
    val bestPlacementWorkoutId: Long? = null
)

/**
 * Read-only SQLite queries powering personal insight pillars 1, 2, 3, 4 (temperature), and 6
 * (`REQ-SPT-007`, `ATT-9840`). Zero schema migrations; every cursor closed via `.use {}`.
 */
internal object SportingJourneyInsightQueries {

    fun queryRaceAndEpicSpotlight(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        locale: Locale,
        photoFileExists: (String) -> Boolean
    ): SportingRaceAndEpicSpotlight? {
        val raceSnapshot = queryRaceResultsSnapshot(db, schema, filter, locale)
        val epics = queryEpicHighlights(db, schema, filter, locale, photoFileExists)
        val spotlight = SportingRaceAndEpicSpotlight(
            racePrs = raceSnapshot.racePrs,
            totalRacesCount = raceSnapshot.totalRacesCount,
            podiumCount = raceSnapshot.podiumCount,
            bestPlacement = raceSnapshot.bestPlacement,
            bestPlacementEventName = raceSnapshot.bestPlacementEventName,
            bestPlacementWorkoutId = raceSnapshot.bestPlacementWorkoutId,
            epicWorkouts = epics
        )
        return spotlight.takeIf { it.hasContent }
    }

    /**
     * Loads distinct local workout dates once so both badge streak and consistency streak
     * calculators share a single `SELECT DISTINCT date(...)` scan (`REQ-SPT-010.3`).
     */
    fun queryDistinctActiveLocalDates(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): List<LocalDate>? {
        val query = """
            SELECT DISTINCT date(${schema.timeStartCol}, 'localtime') AS local_day
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.timeStartCol} IS NOT NULL
            ORDER BY local_day ASC
        """.trimIndent()
        return runRecoverableSql(null) {
            db.rawQuery(query, filter.argsArray).use { cursor -> readLocalDates(cursor) }
        }
    }

    fun computeConsistencyStreaks(
        dates: List<LocalDate>?,
        today: LocalDate
    ): SportingConsistencyStreaks? {
        if (dates == null) return null
        val streaks = SportingJourneyCalculator.calculateConsistencyStreaks(dates, today)
        return streaks.takeIf { it.hasContent }
    }

    fun queryConsistencyStreaks(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        today: LocalDate
    ): SportingConsistencyStreaks? = computeConsistencyStreaks(
        dates = queryDistinctActiveLocalDates(db, schema, filter),
        today = today
    )

    private fun readLocalDates(cursor: Cursor): List<LocalDate> {
        val dates = mutableListOf<LocalDate>()
        val idx = cursor.getColumnIndex("local_day")
        if (idx >= 0) {
            while (cursor.moveToNext()) {
                val raw = if (!cursor.isNull(idx)) cursor.getString(idx) else null
                parseLocalDate(raw)?.let { dates.add(it) }
            }
        }
        return dates
    }

    fun queryGearCompanion(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        equipmentLookup: (Long) -> EquipmentMeta?
    ): SportingGearCompanion? {
        val query = """
            SELECT ${schema.equipmentIdCol} AS eq_id,
                   COUNT(*) AS cnt,
                   IFNULL(SUM(${schema.distanceCol}), 0.0) AS sum_dist,
                   IFNULL(SUM(${schema.activeTimeCol}), 0) AS sum_active_s
            FROM ${schema.table}
            WHERE ${filter.whereSql}
              AND ${schema.equipmentIdCol} IS NOT NULL
              AND ${schema.equipmentIdCol} > 0
            GROUP BY ${schema.equipmentIdCol}
            ORDER BY sum_dist DESC, cnt DESC
        """.trimIndent()
        return runRecoverableSql(null) {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                findTopResolvedEquipment(cursor, equipmentLookup)
            }
        }
    }

    fun queryCommuteImpact(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): SportingCommuteImpact? {
        val query = """
            SELECT COUNT(*) AS cnt,
                   IFNULL(SUM(${schema.distanceCol}), 0.0) AS sum_dist
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.commuteCol} = 1
        """.trimIndent()
        return runRecoverableSql(null) {
            db.rawQuery(query, filter.argsArray).use { cursor -> readCommuteImpactCursor(cursor) }
        }
    }

    private fun readCommuteImpactCursor(cursor: Cursor): SportingCommuteImpact? {
        val count = if (cursor.moveToFirst()) cursor.getInt(cursor.getColumnIndexOrThrow("cnt")) else 0
        return if (count > 0) {
            val distanceKm = cursor.getDouble(cursor.getColumnIndexOrThrow("sum_dist")) / INSIGHT_METERS_PER_KM
            SportingCommuteImpact(
                commuteCount = count,
                totalDistanceKm = distanceKm,
                co2AvoidedKg = SportingJourneyCalculator.calculateCommuteCo2AvoidedKg(distanceKm)
            )
        } else {
            null
        }
    }

    /**
     * Queries coldest (`MIN`) and hottest (`MAX`) plausible outdoor temperatures in a single
     * consolidated `ExtremumValues` scan ordered by `w.timeStart DESC` so ties deterministically
     * pick the most recent session (`REQ-SPT-007.4`, `REQ-SPT-010.3`).
     */
    fun queryTemperatureExtremes(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        locale: Locale
    ): SportingTemperatureExtremes? {
        val minTemp = SportingJourneyCalculator.OUTDOOR_TEMP_MIN_C
        val maxTemp = SportingJourneyCalculator.OUTDOOR_TEMP_MAX_C
        val query = """
            SELECT w.${schema.idCol} AS w_id,
                   w.${schema.nameCol} AS w_name,
                   w.${schema.timeStartCol} AS w_time,
                   e.${schema.extremaTypeCol} AS ext_type,
                   e.${schema.extremaValueCol} AS temp_val
            FROM ${schema.table} w
            INNER JOIN ${schema.extremaTable} e ON w.${schema.idCol} = e.${schema.extremaWorkoutIdCol}
            WHERE ${filter.whereSqlJoined}
              AND e.${schema.extremaSensorTypeCol} = '${SensorType.TEMPERATURE.name}'
              AND e.${schema.extremaTypeCol} IN ('${ExtremaType.MIN.name}', '${ExtremaType.MAX.name}')
              AND e.${schema.extremaValueCol} >= $minTemp
              AND e.${schema.extremaValueCol} <= $maxTemp
            ORDER BY w.${schema.timeStartCol} DESC
        """.trimIndent()
        val displayFormat = SimpleDateFormat("d MMM yyyy", locale)
        return runRecoverableSql(null) {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readTemperatureExtremesCursor(cursor, displayFormat)
            }
        }
    }

    fun queryPhotoMemories(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        locale: Locale,
        photoFileExists: (String) -> Boolean
    ): List<SportingPhotoMemory> {
        val query = """
            SELECT p.${schema.photoIdCol} AS p_id,
                   p.${schema.photoWorkoutIdCol} AS w_id,
                   p.${schema.photoFilePathCol} AS p_path,
                   p.${schema.photoCaptionCol} AS p_caption,
                   w.${schema.nameCol} AS w_name,
                   w.${schema.timeStartCol} AS w_time
            FROM ${schema.photosTable} p
            INNER JOIN ${schema.table} w ON p.${schema.photoWorkoutIdCol} = w.${schema.idCol}
            WHERE ${filter.whereSqlJoined}
              AND p.${schema.photoFilePathCol} IS NOT NULL
              AND p.${schema.photoFilePathCol} != ''
            ORDER BY COALESCE(p.${schema.photoTakenAtCol}, 0) DESC,
                     w.${schema.timeStartCol} DESC,
                     p.${schema.photoIdCol} DESC
            LIMIT ${MAX_PHOTO_MEMORIES * PHOTO_QUERY_OVERSAMPLE}
        """.trimIndent()
        val displayFormat = SimpleDateFormat("d MMM yyyy", locale)
        return runRecoverableSql(emptyList()) {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readPhotoMemoriesCursor(cursor, displayFormat, photoFileExists)
            }
        }
    }

    private fun readPhotoMemoriesCursor(
        cursor: Cursor,
        displayFormat: SimpleDateFormat,
        photoFileExists: (String) -> Boolean
    ): List<SportingPhotoMemory> {
        val memories = mutableListOf<SportingPhotoMemory>()
        val pIdIdx = cursor.getColumnIndexOrThrow("p_id")
        val wIdIdx = cursor.getColumnIndexOrThrow("w_id")
        val pathIdx = cursor.getColumnIndexOrThrow("p_path")
        val capIdx = cursor.getColumnIndexOrThrow("p_caption")
        val nameIdx = cursor.getColumnIndexOrThrow("w_name")
        val timeIdx = cursor.getColumnIndexOrThrow("w_time")
        while (cursor.moveToNext() && memories.size < MAX_PHOTO_MEMORIES) {
            val filePath = cursor.getString(pathIdx).orEmpty().trim()
            if (filePath.isNotEmpty() && photoFileExists(filePath)) {
                memories.add(
                    SportingPhotoMemory(
                        photoId = cursor.getLong(pIdIdx),
                        workoutId = cursor.getLong(wIdIdx),
                        filePath = filePath,
                        workoutName = getNullableString(cursor, nameIdx)?.trim().orEmpty(),
                        dateFormatted = formatRawDate(getNullableString(cursor, timeIdx), displayFormat),
                        caption = getNullableString(cursor, capIdx)?.trim()?.takeIf { it.isNotEmpty() }
                    )
                )
            }
        }
        return memories
    }

    private fun queryRaceResultsSnapshot(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        locale: Locale
    ): RaceResultsSnapshot {
        val whereParts = mutableListOf(
            "(r.${RaceResultsSchema.WORKOUT_ID} IS NULL OR w.${schema.finishedCol} = 1)"
        )
        val args = mutableListOf<String>()
        when (filter.sportFilter) {
            SportingSportFilter.ALL -> Unit
            SportingSportFilter.CYCLING -> whereParts.add(
                "COALESCE(NULLIF(TRIM(r.${RaceResultsSchema.B_SPORT}), ''), w.${schema.sportCol}) = 'BIKE'"
            )
            SportingSportFilter.RUNNING -> whereParts.add(
                "COALESCE(NULLIF(TRIM(r.${RaceResultsSchema.B_SPORT}), ''), w.${schema.sportCol}) = 'RUN'"
            )
        }
        if (filter.horizon is SportingHorizon.Year) {
            whereParts.add(
                "CASE WHEN NULLIF(TRIM(r.${RaceResultsSchema.RACE_DATE}), '') IS NOT NULL " +
                    "THEN substr(TRIM(r.${RaceResultsSchema.RACE_DATE}), 1, 4) " +
                    "ELSE strftime('%Y', w.${schema.timeStartCol}, 'localtime') END = ?"
            )
            args.add(filter.horizon.year.toString())
        }
        val query = """
            SELECT r.${RaceResultsSchema.C_ID} AS r_id,
                   r.${RaceResultsSchema.WORKOUT_ID} AS w_id,
                   r.${RaceResultsSchema.EVENT_NAME} AS r_event,
                   r.${RaceResultsSchema.RACE_DATE} AS r_date,
                   r.${RaceResultsSchema.DISTANCE_CATEGORY} AS r_cat,
                   r.${RaceResultsSchema.OFFICIAL_TIME_MS} AS r_time_ms,
                   r.${RaceResultsSchema.PLACE_OVERALL} AS p_ovr,
                   r.${RaceResultsSchema.TOTAL_FINISHERS} AS t_fin,
                   r.${RaceResultsSchema.PLACE_AGE_GROUP} AS p_ag,
                   r.${RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS} AS t_ag,
                   w.${schema.nameCol} AS w_name,
                   w.${schema.timeStartCol} AS w_time
            FROM ${RaceResultsSchema.TABLE} r
            LEFT JOIN ${schema.table} w ON r.${RaceResultsSchema.WORKOUT_ID} = w.${schema.idCol}
            WHERE ${whereParts.joinToString(" AND ")}
            ORDER BY COALESCE(NULLIF(TRIM(r.${RaceResultsSchema.RACE_DATE}), ''), w.${schema.timeStartCol}) DESC
        """.trimIndent()
        val argsArr = if (args.isEmpty()) null else args.toTypedArray()
        return runRecoverableSql(RaceResultsSnapshot()) {
            db.rawQuery(query, argsArr).use { cursor -> parseRaceResultsCursor(cursor, locale) }
        }
    }

    private class RaceCursorIndices(cursor: Cursor) {
        val wId = cursor.getColumnIndexOrThrow("w_id")
        val event = cursor.getColumnIndexOrThrow("r_event")
        val rDate = cursor.getColumnIndexOrThrow("r_date")
        val cat = cursor.getColumnIndexOrThrow("r_cat")
        val timeMs = cursor.getColumnIndexOrThrow("r_time_ms")
        val pOvr = cursor.getColumnIndexOrThrow("p_ovr")
        val tFin = cursor.getColumnIndexOrThrow("t_fin")
        val pAg = cursor.getColumnIndexOrThrow("p_ag")
        val tAg = cursor.getColumnIndexOrThrow("t_ag")
        val wName = cursor.getColumnIndexOrThrow("w_name")
        val wTime = cursor.getColumnIndexOrThrow("w_time")
    }

    private fun parseRaceResultsCursor(cursor: Cursor, locale: Locale): RaceResultsSnapshot {
        val displayFormat = SimpleDateFormat("d MMM yyyy", locale)
        val idx = RaceCursorIndices(cursor)
        val bestPrByPreset = LinkedHashMap<RaceDistancePreset, SportingRacePr>()
        var totalRaces = 0
        var podiumCount = 0
        var bestCandidate: PlacementCandidate? = null

        while (cursor.moveToNext()) {
            totalRaces++
            val workoutId = if (!cursor.isNull(idx.wId)) cursor.getLong(idx.wId).takeIf { it > 0L } else null
            val eventName = resolveRaceEventName(cursor, idx)
            val dateFormatted = formatRaceRowDate(cursor, idx, displayFormat)
            recordBestPresetPr(cursor, idx, workoutId, eventName, dateFormatted, bestPrByPreset)

            val placeOverall = getNullableInt(cursor, idx.pOvr)
            val placeAgeGroup = getNullableInt(cursor, idx.pAg)
            if (SportingJourneyCalculator.isPodiumPlace(placeOverall) ||
                SportingJourneyCalculator.isPodiumPlace(placeAgeGroup)
            ) {
                podiumCount++
            }
            val candidate = evaluatePlacement(
                workoutId = workoutId,
                eventName = eventName,
                placeOverall = placeOverall,
                totalFinishers = getNullableInt(cursor, idx.tFin),
                placeAgeGroup = placeAgeGroup,
                totalAgeGroup = getNullableInt(cursor, idx.tAg)
            )
            if (candidate != null && (bestCandidate == null || isBetterPlacement(candidate, bestCandidate))) {
                bestCandidate = candidate
            }
        }

        val orderedPresets = RaceDistancePreset.STANDARD_PRESETS.mapNotNull { bestPrByPreset[it] }

        return RaceResultsSnapshot(
            racePrs = orderedPresets,
            totalRacesCount = totalRaces,
            podiumCount = podiumCount,
            bestPlacement = bestCandidate?.placement,
            bestPlacementEventName = bestCandidate?.eventName,
            bestPlacementWorkoutId = bestCandidate?.workoutId
        )
    }

    private fun resolveRaceEventName(cursor: Cursor, idx: RaceCursorIndices): String =
        getNullableString(cursor, idx.event)?.trim()?.takeIf { it.isNotEmpty() }
            ?: getNullableString(cursor, idx.wName)?.trim().orEmpty()

    private fun formatRaceRowDate(
        cursor: Cursor,
        idx: RaceCursorIndices,
        displayFormat: SimpleDateFormat
    ): String {
        val localRaceDate = getNullableString(cursor, idx.rDate)?.trim()?.takeIf { it.isNotEmpty() }
        return if (localRaceDate != null) {
            formatLocalDateStr(localRaceDate, displayFormat)
        } else {
            formatRawDate(getNullableString(cursor, idx.wTime), displayFormat)
        }
    }

    private fun recordBestPresetPr(
        cursor: Cursor,
        idx: RaceCursorIndices,
        workoutId: Long?,
        eventName: String,
        dateFormatted: String,
        bestPrByPreset: MutableMap<RaceDistancePreset, SportingRacePr>
    ) {
        val preset = RaceDistancePreset.fromCategoryKey(getNullableString(cursor, idx.cat))
            ?.takeIf { it != RaceDistancePreset.PRESET_CUSTOM }
        val officialTimeMs = if (!cursor.isNull(idx.timeMs)) cursor.getLong(idx.timeMs) else 0L
        if (preset != null && officialTimeMs > 0L) {
            val existing = bestPrByPreset[preset]
            if (existing == null || officialTimeMs < existing.officialTimeMs) {
                bestPrByPreset[preset] = SportingRacePr(
                    preset = preset,
                    officialTimeMs = officialTimeMs,
                    eventName = eventName,
                    dateFormatted = dateFormatted,
                    workoutId = workoutId
                )
            }
        }
    }

    private fun queryEpicHighlights(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        locale: Locale,
        photoFileExists: (String) -> Boolean
    ): List<SportingEpicHighlight> {
        val query = """
            SELECT ${schema.idCol},
                   ${schema.nameCol},
                   ${schema.timeStartCol},
                   ${schema.distanceCol},
                   ${schema.ascendingCol},
                   ${schema.descriptionCol},
                   ${schema.goalCol}
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.epicCol} = 1
            ORDER BY ${schema.distanceCol} DESC,
                     ${schema.ascendingCol} DESC,
                     ${schema.timeStartCol} DESC
            LIMIT $MAX_EPIC_HIGHLIGHTS
        """.trimIndent()
        val displayFormat = SimpleDateFormat("d MMM yyyy", locale)
        return runRecoverableSql(emptyList()) {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readEpicHighlightsCursor(cursor, db, schema, displayFormat, photoFileExists)
            }
        }
    }

    private fun readEpicHighlightsCursor(
        cursor: Cursor,
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        displayFormat: SimpleDateFormat,
        photoFileExists: (String) -> Boolean
    ): List<SportingEpicHighlight> {
        val epics = mutableListOf<SportingEpicHighlight>()
        val idIdx = cursor.getColumnIndexOrThrow(schema.idCol)
        val nameIdx = cursor.getColumnIndexOrThrow(schema.nameCol)
        val timeIdx = cursor.getColumnIndexOrThrow(schema.timeStartCol)
        val distIdx = cursor.getColumnIndexOrThrow(schema.distanceCol)
        val ascIdx = cursor.getColumnIndexOrThrow(schema.ascendingCol)
        val descIdx = cursor.getColumnIndexOrThrow(schema.descriptionCol)
        val goalIdx = cursor.getColumnIndexOrThrow(schema.goalCol)
        while (cursor.moveToNext()) {
            val workoutId = cursor.getLong(idIdx)
            val description = getNullableString(cursor, descIdx)?.trim()?.takeIf { it.isNotEmpty() }
            val goal = getNullableString(cursor, goalIdx)?.trim()?.takeIf { it.isNotEmpty() }
            val callout = (description ?: goal)?.take(STORY_CALLOUT_MAX_CHARS)
            epics.add(
                SportingEpicHighlight(
                    workoutId = workoutId,
                    name = getNullableString(cursor, nameIdx)?.trim().orEmpty(),
                    dateFormatted = formatRawDate(getNullableString(cursor, timeIdx), displayFormat),
                    storyCallout = callout,
                    distanceKm = cursor.getDouble(distIdx) / INSIGHT_METERS_PER_KM,
                    elevationM = cursor.getInt(ascIdx).coerceAtLeast(0),
                    photoFilePath = queryFirstPhotoForWorkout(db, schema, workoutId, photoFileExists)
                )
            )
        }
        return epics
    }

    private fun queryFirstPhotoForWorkout(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        workoutId: Long,
        photoFileExists: (String) -> Boolean
    ): String? {
        val query = """
            SELECT ${schema.photoFilePathCol}
            FROM ${schema.photosTable}
            WHERE ${schema.photoWorkoutIdCol} = ?
              AND ${schema.photoFilePathCol} IS NOT NULL
              AND ${schema.photoFilePathCol} != ''
            ORDER BY ${schema.photoIdCol} ASC
            LIMIT $MAX_EPIC_PHOTO_CANDIDATES
        """.trimIndent()
        return runRecoverableSql(null) {
            db.rawQuery(query, arrayOf(workoutId.toString())).use { cursor ->
                findFirstExistingPhotoPath(cursor, photoFileExists)
            }
        }
    }

    private fun findFirstExistingPhotoPath(cursor: Cursor, photoFileExists: (String) -> Boolean): String? {
        while (cursor.moveToNext()) {
            val path = cursor.getString(0)?.trim().orEmpty()
            if (path.isNotEmpty() && photoFileExists(path)) return path
        }
        return null
    }

    private fun readTemperatureExtremesCursor(
        cursor: Cursor,
        displayFormat: SimpleDateFormat
    ): SportingTemperatureExtremes? {
        val idIdx = cursor.getColumnIndexOrThrow("w_id")
        val nameIdx = cursor.getColumnIndexOrThrow("w_name")
        val timeIdx = cursor.getColumnIndexOrThrow("w_time")
        val typeIdx = cursor.getColumnIndexOrThrow("ext_type")
        val tempIdx = cursor.getColumnIndexOrThrow("temp_val")
        var coldest: SportingTemperatureExtreme? = null
        var hottest: SportingTemperatureExtreme? = null

        while (cursor.moveToNext()) {
            if (cursor.isNull(tempIdx) || cursor.isNull(typeIdx)) continue
            val temp = cursor.getDouble(tempIdx)
            if (SportingJourneyCalculator.isPlausibleOutdoorTemperature(temp)) {
                val extType = cursor.getString(typeIdx)
                if (extType == ExtremaType.MIN.name && (coldest == null || temp < coldest.tempCelsius)) {
                    coldest = readTemperatureExtremeRow(cursor, idIdx, nameIdx, timeIdx, temp, displayFormat)
                } else if (extType == ExtremaType.MAX.name && (hottest == null || temp > hottest.tempCelsius)) {
                    hottest = readTemperatureExtremeRow(cursor, idIdx, nameIdx, timeIdx, temp, displayFormat)
                }
            }
        }
        return SportingTemperatureExtremes(coldest = coldest, hottest = hottest).takeIf { it.hasContent }
    }

    private fun readTemperatureExtremeRow(
        cursor: Cursor,
        idIdx: Int,
        nameIdx: Int,
        timeIdx: Int,
        tempCelsius: Double,
        displayFormat: SimpleDateFormat
    ): SportingTemperatureExtreme = SportingTemperatureExtreme(
        tempCelsius = tempCelsius,
        workoutId = cursor.getLong(idIdx),
        workoutName = getNullableString(cursor, nameIdx)?.trim().orEmpty(),
        dateFormatted = formatRawDate(getNullableString(cursor, timeIdx), displayFormat)
    )

    private fun findTopResolvedEquipment(
        cursor: Cursor,
        equipmentLookup: (Long) -> EquipmentMeta?
    ): SportingGearCompanion? {
        val idIdx = cursor.getColumnIndexOrThrow("eq_id")
        val cntIdx = cursor.getColumnIndexOrThrow("cnt")
        val distIdx = cursor.getColumnIndexOrThrow("sum_dist")
        val activeIdx = cursor.getColumnIndexOrThrow("sum_active_s")
        while (cursor.moveToNext()) {
            val eqId = cursor.getLong(idIdx)
            val meta = equipmentLookup(eqId)
            if (meta != null && meta.name.isNotBlank()) {
                return SportingGearCompanion(
                    equipmentId = eqId,
                    name = meta.name.trim(),
                    sportType = meta.sportType,
                    workoutCount = cursor.getInt(cntIdx),
                    totalDistanceKm = cursor.getDouble(distIdx) / INSIGHT_METERS_PER_KM,
                    totalActiveHours = cursor.getLong(activeIdx).toDouble() / INSIGHT_SECONDS_PER_HOUR
                )
            }
        }
        return null
    }

    private fun evaluatePlacement(
        workoutId: Long?,
        eventName: String,
        placeOverall: Int?,
        totalFinishers: Int?,
        placeAgeGroup: Int?,
        totalAgeGroup: Int?
    ): PlacementCandidate? = when {
        SportingJourneyCalculator.isPodiumPlace(placeOverall) -> PlacementCandidate(
            workoutId = workoutId,
            eventName = eventName,
            placement = PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, placeOverall!!),
            tier = INSIGHT_RANK_TIER_OVERALL_PODIUM,
            score = placeOverall
        )
        SportingJourneyCalculator.isPodiumPlace(placeAgeGroup) -> PlacementCandidate(
            workoutId = workoutId,
            eventName = eventName,
            placement = PodiumPlacement(PodiumPlacementKind.AGE_GROUP_PODIUM, placeAgeGroup!!),
            tier = INSIGHT_RANK_TIER_AG_PODIUM,
            score = placeAgeGroup
        )
        SportingJourneyCalculator.isTopTenPercentPlacement(placeOverall, totalFinishers) -> {
            val ratio = placeOverall!!.toDouble() / totalFinishers!!.toDouble()
            val pct = ceil(ratio * INSIGHT_PERCENT_SCALE).toInt().coerceAtLeast(1)
            PlacementCandidate(
                workoutId = workoutId,
                eventName = eventName,
                placement = PodiumPlacement(PodiumPlacementKind.OVERALL_TOP_TEN_PERCENT, pct),
                tier = INSIGHT_RANK_TIER_TOP_TEN,
                score = (ratio * INSIGHT_RANK_PERCENTILE_SCALE).roundToInt()
            )
        }
        SportingJourneyCalculator.isTopTenPercentPlacement(placeAgeGroup, totalAgeGroup) -> {
            val ratio = placeAgeGroup!!.toDouble() / totalAgeGroup!!.toDouble()
            val pct = ceil(ratio * INSIGHT_PERCENT_SCALE).toInt().coerceAtLeast(1)
            PlacementCandidate(
                workoutId = workoutId,
                eventName = eventName,
                placement = PodiumPlacement(PodiumPlacementKind.AGE_GROUP_TOP_TEN_PERCENT, pct),
                tier = INSIGHT_RANK_TIER_TOP_TEN,
                score = (ratio * INSIGHT_RANK_PERCENTILE_SCALE).roundToInt()
            )
        }
        else -> null
    }

    private fun isBetterPlacement(candidate: PlacementCandidate, current: PlacementCandidate): Boolean =
        candidate.tier < current.tier ||
            (candidate.tier == current.tier && candidate.score < current.score)

    private fun parseLocalDate(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        return try {
            LocalDate.parse(raw.trim().take(ISO_DATE_PREFIX_LENGTH))
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun parseDateOrNull(format: SimpleDateFormat, value: String) = try {
        format.parse(value)
    } catch (_: ParseException) {
        null
    }

    private fun formatLocalDateStr(raw: String, displayFormat: SimpleDateFormat): String {
        val localDateTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        val localDateOnlyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        val parsed = parseDateOrNull(localDateTimeFormat, raw)
            ?: parseDateOrNull(localDateOnlyFormat, raw.take(ISO_DATE_PREFIX_LENGTH))
        return parsed?.let { displayFormat.format(it) } ?: raw
    }

    private fun formatRawDate(raw: String?, displayFormat: SimpleDateFormat): String {
        if (raw.isNullOrBlank()) return ""
        val dbDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val dateOnlyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        val parsed = parseDateOrNull(dbDateFormat, raw)
            ?: parseDateOrNull(dateOnlyFormat, raw.take(ISO_DATE_PREFIX_LENGTH))
        return parsed?.let { displayFormat.format(it) } ?: raw
    }

    private fun getNullableInt(cursor: Cursor, idx: Int): Int? =
        if (idx >= 0 && !cursor.isNull(idx)) cursor.getInt(idx) else null

    private fun getNullableString(cursor: Cursor, idx: Int): String? =
        if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
}
