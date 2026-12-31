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

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.DailySportActivity
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.DailySportContribution
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.DetailedStats
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.LongestWorkout
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.MAX_SUMMARY_THUMBNAIL_TRACKS
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodMarkerType
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodPeakMarker
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodType
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.SportStats
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.YearlySportContribution
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.buildRegionPreviews
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.resolvePrimaryRegionForSports
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
import com.atrainingtracker.trainingtracker.ui.util.MigrationStatus
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Stateless reactive in-memory projection of historical period summaries (`DAY`, `WEEK`, `MONTH`,
 * `YEAR`) derived directly from [WorkoutRepository.allWorkouts] on [defaultDispatcher]
 * (`REQ-PER-056`, `REQ-DAT-057.1`, `REQ-DAT-057.4`).
 *
 * Replaces the legacy `PeriodSummaries.db` SQLite materialized-view cache and stores one-time
 * disk-cleanup state in [SettingsDataStore] without raw `PreferenceManager` access.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PeriodsRepository @VisibleForTesting internal constructor(
    @Suppress("UNUSED_PARAMETER") application: Application,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val workoutRepo: WorkoutRepository = WorkoutRepository.getInstance(application),
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
    private val localeProvider: () -> Locale = { Locale.getDefault() }
) {

    internal val scope = CoroutineScope(defaultDispatcher + SupervisorJob())

    val groupedPeriods: StateFlow<List<List<PeriodSummary>>> = workoutRepo.allWorkouts
        .map { list -> list.filter { it.finished && it.startTimeS > 0L } }
        .distinctUntilChangedBy { finished -> finished.map(WorkoutData::toPeriodProjectionKey) }
        .mapLatest { finished ->
            buildGroupedPeriods(
                workouts = finished,
                zone = zoneProvider(),
                locale = localeProvider()
            )
        }
        .flowOn(defaultDispatcher)
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = STOP_TIMEOUT_MS),
            initialValue = listOf(emptyList(), emptyList(), emptyList(), emptyList())
        )

    /** Retained as constant `null` for UI/ViewModel contract compatibility (no SQLite migration required). */
    val migrationStatus: StateFlow<MigrationStatus?> = MutableStateFlow(null)

    /**
     * Returns all finished workouts within `[startS, endS]` sorted ascending by `startTimeS`,
     * served directly from [WorkoutRepository.allWorkouts] without SQLite cursors (`REQ-PER-056.2`).
     */
    fun getWorkoutsForRange(startS: Long, endS: Long): List<WorkoutData> =
        workoutRepo.allWorkouts.value
            .asSequence()
            .filter { it.finished && it.startTimeS in startS..endS }
            .sortedBy { it.startTimeS }
            .toList()

    /**
     * Pure in-memory aggregation of finished workouts into `[DAY, WEEK, MONTH, YEAR]` lists sorted
     * by `sortKey DESC` with DST-safe bounds (`REQ-PER-015`), active-locale formatting (`REQ-PER-028`),
     * bounded mini-map metadata (`REQ-PER-039`, `REQ-PER-046`), and contribution maps (`REQ-PER-025`, `REQ-PER-027`).
     */
    @VisibleForTesting
    internal fun buildGroupedPeriods(
        workouts: List<WorkoutData>,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault()
    ): List<List<PeriodSummary>> {
        val validWorkouts = workouts.filter { it.finished && it.startTimeS > 0L }
        if (validWorkouts.isEmpty()) {
            return listOf(emptyList(), emptyList(), emptyList(), emptyList())
        }
        val formatters = PeriodFormatters(
            day = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale),
            month = DateTimeFormatter.ofPattern("MMMM yyyy", locale),
            year = DateTimeFormatter.ofPattern("yyyy", locale)
        )

        return listOf(
            PeriodType.DAY,
            PeriodType.WEEK,
            PeriodType.MONTH,
            PeriodType.YEAR
        ).map { periodType ->
            validWorkouts
                .groupBy { w -> getPeriodSortKey(w.startTimeS, periodType, zone) }
                .entries
                .sortedByDescending { it.key }
                .map { (sortKey, groupWorkouts) ->
                    aggregateWorkoutsToPeriod(groupWorkouts, periodType, sortKey, zone, locale, formatters)
                }
        }
    }

    private fun aggregateWorkoutsToPeriod(
        workouts: List<WorkoutData>,
        type: PeriodType,
        sortKey: String,
        zone: ZoneId,
        locale: Locale,
        formatters: PeriodFormatters
    ): PeriodSummary {
        val sampleDate = Instant.ofEpochSecond(workouts.first().startTimeS).atZone(zone).toLocalDate()
        val periodMetadata = computePeriodRangeAndLabels(sampleDate, type, zone, locale, formatters)
        val bounds = calculateWorkoutsBounds(workouts)
        val longest = workouts.maxByOrNull { it.activeTimeSec } ?: workouts.first()
        val north = workouts.maxByOrNull { it.maxLat ?: -MAX_LAT } ?: longest
        val south = workouts.minByOrNull { it.minLat ?: MAX_LAT } ?: longest
        val east = workouts.maxByOrNull { it.maxLng ?: -MAX_LNG } ?: longest
        val west = workouts.minByOrNull { it.minLng ?: MAX_LNG } ?: longest

        val base = PeriodSummary(
            periodLabel = periodMetadata.label,
            periodDateRange = periodMetadata.dateRange,
            periodType = type,
            startTimestampS = periodMetadata.startS,
            endTimestampS = periodMetadata.endS,
            totalWorkouts = workouts.size,
            totalDurationSec = workouts.sumOf { it.activeTimeSec },
            totalDistance = workouts.sumOf { it.totalDistance },
            sportStats = buildSportStatsMap(workouts),
            sortKey = sortKey,
            minLat = bounds?.southwest?.latitude ?: MAX_LAT,
            minLng = bounds?.southwest?.longitude ?: MAX_LNG,
            maxLat = bounds?.northeast?.latitude ?: -MAX_LAT,
            maxLng = bounds?.northeast?.longitude ?: -MAX_LNG,
            longestId = longest.id,
            longestDurationS = longest.activeTimeSec,
            northId = north.id,
            southId = south.id,
            eastId = east.id,
            westId = west.id
        )
        return enrich(base, workouts, zone)
    }

    private fun buildSportStatsMap(workouts: List<WorkoutData>): Map<BSportType, SportStats> =
        workouts.groupBy { it.bSportType }.mapValues { (_, sportWorkouts) ->
            val detailed = sportWorkouts.groupBy { it.sportName }.mapValues { (_, detW) ->
                DetailedStats(
                    count = detW.size,
                    totalDurationSec = detW.sumOf { it.activeTimeSec },
                    totalDistanceMeters = detW.sumOf { it.totalDistance },
                    totalAscentMeters = detW.sumOf { it.ascentMeters }
                )
            }
            val longestInSport = sportWorkouts.maxByOrNull { it.activeTimeSec } ?: sportWorkouts.first()
            SportStats(
                count = sportWorkouts.size,
                totalDurationSec = sportWorkouts.sumOf { it.activeTimeSec },
                totalDistanceMeters = sportWorkouts.sumOf { it.totalDistance },
                totalAscentMeters = sportWorkouts.sumOf { it.ascentMeters },
                detailedSportStats = detailed,
                longestWorkout = longestInSport.toLongestWorkout()
            )
        }

    internal fun enrich(
        summary: PeriodSummary,
        groupWorkouts: List<WorkoutData>,
        zone: ZoneId = zoneProvider()
    ): PeriodSummary {
        val anchorIds = resolveAnchorIds(summary, groupWorkouts)
        val anchorWorkouts = if (groupWorkouts.isNotEmpty()) {
            groupWorkouts.filter { it.id in anchorIds }
        } else {
            emptyList()
        }
        val regionPreviews = if (groupWorkouts.isNotEmpty()) {
            buildRegionPreviews(groupWorkouts)
        } else {
            summary.regionSummaries
        }
        val resolvedPrimary = resolvePrimaryRegionForSports(regionPreviews, sports = null)
        val curatedPolylines = resolveCuratedPolylines(summary, groupWorkouts, resolvedPrimary?.second)
        val anchorPolylineMap = resolveAnchorPolylineMap(summary, groupWorkouts, anchorIds, anchorWorkouts)

        return summary.copy(
            sportStats = enrichSportStats(summary.sportStats, groupWorkouts),
            polylines = curatedPolylines,
            workoutIdToPolylineMap = anchorPolylineMap,
            workoutIdToAllPolylinesMap = emptyMap(),
            workoutIdToPathMap = emptyMap(),
            workoutIdToSportMap = if (groupWorkouts.isNotEmpty()) {
                groupWorkouts.associate { it.id to it.bSportType }
            } else {
                summary.workoutIdToSportMap
            },
            yearlySportContributions = buildYearlyContributions(summary, groupWorkouts, zone),
            dailySportContributions = buildDailyContributions(summary, groupWorkouts, zone),
            regionSummaries = regionPreviews,
            primaryRegionSummary = resolvedPrimary?.first ?: summary.primaryRegionSummary,
            extremaMarkers = buildExtremaMarkers(anchorWorkouts)
        )
    }

    private fun resolveAnchorIds(summary: PeriodSummary, groupWorkouts: List<WorkoutData>): Set<Long> {
        val trueLongestId = groupWorkouts.maxByOrNull { it.activeTimeSec }?.id ?: summary.longestId
        return setOf(trueLongestId, summary.northId, summary.southId, summary.eastId, summary.westId)
            .filterTo(linkedSetOf()) { it != -1L }
    }

    private fun resolveCuratedPolylines(
        summary: PeriodSummary,
        groupWorkouts: List<WorkoutData>,
        primaryPolylines: List<String>?
    ): List<String> = when {
        !primaryPolylines.isNullOrEmpty() -> primaryPolylines
        groupWorkouts.isNotEmpty() -> groupWorkouts
            .asSequence()
            .filter { it.mapPolyline.isNotEmpty() }
            .sortedByDescending { it.startTimeS }
            .take(MAX_SUMMARY_THUMBNAIL_TRACKS)
            .map { it.mapPolyline }
            .toList()
        summary.polylines.isNotEmpty() -> summary.polylines.take(MAX_SUMMARY_THUMBNAIL_TRACKS)
        else -> emptyList()
    }

    private fun resolveAnchorPolylineMap(
        summary: PeriodSummary,
        groupWorkouts: List<WorkoutData>,
        anchorIds: Set<Long>,
        anchorWorkouts: List<WorkoutData>
    ): Map<Long, String> = if (groupWorkouts.isNotEmpty()) {
        anchorWorkouts.filter { it.mapPolyline.isNotEmpty() }.associate { it.id to it.mapPolyline }
    } else {
        summary.workoutIdToPolylineMap.filterKeys { it in anchorIds }
    }

    private fun enrichSportStats(
        sportStats: Map<BSportType, SportStats>,
        groupWorkouts: List<WorkoutData>
    ): Map<BSportType, SportStats> = sportStats.mapValues { (sport, stats) ->
        val longestWorkoutData = if (groupWorkouts.isNotEmpty()) {
            groupWorkouts.filter { it.bSportType == sport }.maxByOrNull { it.activeTimeSec }
        } else {
            val targetId = stats.longestWorkout?.id ?: -1L
            if (targetId != -1L) workoutRepo.allWorkouts.value.find { it.id == targetId } else null
        }
        longestWorkoutData?.let { stats.copy(longestWorkout = it.toLongestWorkout()) } ?: stats
    }

    private fun buildYearlyContributions(
        summary: PeriodSummary,
        groupWorkouts: List<WorkoutData>,
        zone: ZoneId
    ): Map<BSportType, YearlySportContribution> {
        if (summary.periodType != PeriodType.YEAR || groupWorkouts.isEmpty()) {
            return summary.yearlySportContributions
        }
        val calendarYear = Instant.ofEpochSecond(summary.startTimestampS).atZone(zone).year
        return buildDailySportActivityMaps(groupWorkouts, zone).mapValues { (sport, agg) ->
            YearlySportContribution(
                sportType = sport,
                year = calendarYear,
                dailyActivities = agg.dailyActivities,
                maxDailyDurationSec = agg.maxDurationSec,
                maxDailyDistanceMeters = agg.maxDistanceMeters,
                maxDailyAscentMeters = agg.maxAscentMeters
            )
        }
    }

    private fun buildDailyContributions(
        summary: PeriodSummary,
        groupWorkouts: List<WorkoutData>,
        zone: ZoneId
    ): Map<BSportType, DailySportContribution> {
        val isDailyWindow = summary.periodType == PeriodType.WEEK || summary.periodType == PeriodType.MONTH
        if (!isDailyWindow || groupWorkouts.isEmpty()) {
            return summary.dailySportContributions
        }
        return buildDailySportActivityMaps(groupWorkouts, zone).mapValues { (sport, agg) ->
            DailySportContribution(
                sportType = sport,
                dailyActivities = agg.dailyActivities,
                maxDailyDurationSec = agg.maxDurationSec,
                maxDailyDistanceMeters = agg.maxDistanceMeters,
                maxDailyAscentMeters = agg.maxAscentMeters
            )
        }
    }

    private fun buildExtremaMarkers(anchorWorkouts: List<WorkoutData>): List<PeriodPeakMarker> =
        anchorWorkouts.flatMap { workout ->
            buildList {
                workout.startLatLng?.let {
                    add(
                        PeriodPeakMarker(
                            workout.id,
                            it,
                            R.drawable.control_start,
                            "${workout.workoutName}: Start",
                            PeriodMarkerType.START
                        )
                    )
                }
                workout.endLatLng?.let {
                    add(
                        PeriodPeakMarker(
                            workout.id,
                            it,
                            R.drawable.control_stop,
                            "${workout.workoutName}: End",
                            PeriodMarkerType.END
                        )
                    )
                }
                workout.maxDisplacementLatLng?.let {
                    add(
                        PeriodPeakMarker(
                            workout.id,
                            it,
                            R.drawable.ic_distance,
                            "${workout.workoutName}: Apex",
                            PeriodMarkerType.DISTANCE
                        )
                    )
                }
                workout.maxAltitudeLatLng?.let {
                    add(
                        PeriodPeakMarker(
                            workout.id,
                            it,
                            R.drawable.ic_altitude,
                            "${workout.workoutName}: Max Altitude",
                            PeriodMarkerType.ALTITUDE
                        )
                    )
                }
            }
        }

    private fun buildDailySportActivityMaps(
        workouts: List<WorkoutData>,
        zone: ZoneId
    ): Map<BSportType, DailySportAggregate> =
        workouts.groupBy { it.bSportType }.mapValues { (sport, sportWorkouts) ->
            val dailyMap = linkedMapOf<LocalDate, DailySportActivity>()
            val byDate = sportWorkouts.groupBy { w ->
                if (w.startTimeS > 0L) {
                    Instant.ofEpochSecond(w.startTimeS).atZone(zone).toLocalDate()
                } else {
                    w.localDateTime.toLocalDate()
                }
            }
            for ((date, dayWorkouts) in byDate) {
                dailyMap[date] = DailySportActivity(
                    date = date,
                    bSportType = sport,
                    count = dayWorkouts.size,
                    durationSec = dayWorkouts.sumOf { it.activeTimeSec },
                    distanceMeters = dayWorkouts.sumOf { it.totalDistance },
                    ascentMeters = dayWorkouts.sumOf { it.ascentMeters },
                    workoutIds = dayWorkouts.map { it.id },
                    workoutNames = dayWorkouts.map { it.workoutName }
                )
            }
            DailySportAggregate(
                dailyActivities = dailyMap,
                maxDurationSec = dailyMap.values.maxOfOrNull { it.durationSec } ?: 0L,
                maxDistanceMeters = dailyMap.values.maxOfOrNull { it.distanceMeters } ?: 0.0,
                maxAscentMeters = dailyMap.values.maxOfOrNull { it.ascentMeters } ?: 0L
            )
        }

    private fun computePeriodRangeAndLabels(
        date: LocalDate,
        type: PeriodType,
        zone: ZoneId,
        locale: Locale,
        formatters: PeriodFormatters
    ): PeriodMetadata = when (type) {
        PeriodType.DAY -> {
            val startS = date.atStartOfDay(zone).toEpochSecond()
            PeriodMetadata(startS, calculateDayEnd(startS, zone), date.format(formatters.day), "")
        }
        PeriodType.WEEK -> {
            val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val startS = monday.atStartOfDay(zone).toEpochSecond()
            val endS = calculateWeekEnd(startS, zone)
            val week = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
            val weekYear = date.get(IsoFields.WEEK_BASED_YEAR)
            PeriodMetadata(
                startS = startS,
                endS = endS,
                label = "$weekYear-W${week.toString().padStart(2, '0')}",
                dateRange = DateTimeUtils.formatPeriodDateRange(startS, endS, locale, zone)
            )
        }
        PeriodType.MONTH -> {
            val firstDay = date.with(TemporalAdjusters.firstDayOfMonth())
            val startS = firstDay.atStartOfDay(zone).toEpochSecond()
            val endS = firstDay.plusMonths(1).atStartOfDay(zone).toEpochSecond() - 1
            PeriodMetadata(startS, endS, firstDay.format(formatters.month), "")
        }
        PeriodType.YEAR -> {
            val firstDay = LocalDate.of(date.year, 1, 1)
            val startS = firstDay.atStartOfDay(zone).toEpochSecond()
            val endS = firstDay.plusYears(1).atStartOfDay(zone).toEpochSecond() - 1
            PeriodMetadata(startS, endS, firstDay.format(formatters.year), "")
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun calculateWorkoutsBounds(workouts: List<WorkoutData>): LatLngBounds? {
        val builder = LatLngBounds.Builder()
        var hasPoints = false
        for (workout in workouts) {
            if (includeWorkoutBounds(builder, workout)) {
                hasPoints = true
            }
        }
        return if (hasPoints) {
            try {
                builder.build()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Failed to build period LatLngBounds", e)
                null
            }
        } else {
            null
        }
    }

    private fun includeWorkoutBounds(builder: LatLngBounds.Builder, workout: WorkoutData): Boolean {
        val minLat = workout.minLat
        val maxLat = workout.maxLat
        val minLng = workout.minLng
        val maxLng = workout.maxLng
        val start = workout.startLatLng
        return when {
            hasValidBoundingBox(minLat, maxLat, minLng, maxLng) -> {
                builder.include(LatLng(minLat!!, minLng!!))
                builder.include(LatLng(maxLat!!, maxLng!!))
                true
            }
            start != null && (start.latitude != 0.0 || start.longitude != 0.0) -> {
                builder.include(start)
                true
            }
            else -> false
        }
    }

    private fun hasValidBoundingBox(
        minLat: Double?,
        maxLat: Double?,
        minLng: Double?,
        maxLng: Double?
    ): Boolean = minLat != null && maxLat != null && minLng != null && maxLng != null && minLat < MAX_LAT

    private data class PeriodFormatters(
        val day: DateTimeFormatter,
        val month: DateTimeFormatter,
        val year: DateTimeFormatter
    )

    private data class PeriodMetadata(
        val startS: Long,
        val endS: Long,
        val label: String,
        val dateRange: String
    )

    private data class DailySportAggregate(
        val dailyActivities: Map<LocalDate, DailySportActivity>,
        val maxDurationSec: Long,
        val maxDistanceMeters: Double,
        val maxAscentMeters: Long
    )

    /**
     * Lightweight projection key containing only properties that impact historical period
     * aggregation and card statistics (`REQ-PER-016.1`, `REQ-STB-020.3`).
     */
    internal data class PeriodProjectionKey(
        val id: Long,
        val finished: Boolean,
        val startTimeS: Long,
        val activeTimeSec: Long,
        val totalTimeSec: Long,
        val totalDistance: Double,
        val ascentMeters: Long,
        val sportId: Long,
        val bSportType: BSportType,
        val minLat: Double?,
        val minLng: Double?,
        val maxLat: Double?,
        val maxLng: Double?,
        val polylineHash: Int
    )

    companion object {
        private const val TAG = "PeriodsRepository"
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val MAX_LAT = 90.0
        private const val MAX_LNG = 180.0
        const val PREF_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED = "period_summaries_db_decommissioned_cleaned"
        private const val OBSOLETE_DB_PREFIX = "PeriodSummaries"

        @Volatile
        private var instance: PeriodsRepository? = null

        @JvmStatic
        fun getInstance(context: Context): PeriodsRepository =
            instance ?: synchronized(this) {
                instance ?: run {
                    val app = (context as? Application) ?: (context.applicationContext as? Application)
                        ?: error("Context must be or provide an Application")
                    PeriodsRepository(app).also { instance = it }
                }
            }

        @Suppress("TooGenericExceptionCaught")
        @VisibleForTesting
        fun resetInstanceForTesting() {
            try {
                instance?.scope?.cancel()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Error cancelling scope during resetInstanceForTesting", e)
            }
            instance = null
        }

        @Suppress("TooGenericExceptionCaught")
        @VisibleForTesting
        fun setInstanceForTesting(repo: PeriodsRepository?) {
            if (repo == null) {
                try {
                    instance?.scope?.cancel()
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Log.w(TAG, "Error cancelling scope during setInstanceForTesting", e)
                }
            }
            instance = repo
        }

        @VisibleForTesting
        @JvmStatic
        @JvmOverloads
        fun getPeriodSortKey(
            startTimestampS: Long,
            type: PeriodType,
            zone: ZoneId = ZoneId.systemDefault()
        ): String {
            val dt = Instant.ofEpochSecond(startTimestampS).atZone(zone)
            return when (type) {
                PeriodType.DAY -> dt.format(DateTimeFormatter.ISO_LOCAL_DATE)
                PeriodType.WEEK -> {
                    val week = dt.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                    val year = dt.get(IsoFields.WEEK_BASED_YEAR)
                    "$year-W${week.toString().padStart(2, '0')}"
                }
                PeriodType.MONTH -> dt.format(DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT))
                PeriodType.YEAR -> dt.year.toString()
            }
        }

        @VisibleForTesting
        fun calculateDayEnd(startS: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
            Instant.ofEpochSecond(startS).atZone(zone).toLocalDate()
                .plusDays(1).atStartOfDay(zone).toEpochSecond() - 1

        @VisibleForTesting
        fun calculateWeekEnd(startS: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
            Instant.ofEpochSecond(startS).atZone(zone).toLocalDate()
                .plusWeeks(1).atStartOfDay(zone).toEpochSecond() - 1

        /**
         * Disk-only deletion of obsolete `PeriodSummaries*` SQLite files inside [databasesDir]
         * without touching preferences (`REQ-PER-056.4`, `REQ-MIG-066.1`).
         */
        @Suppress("TooGenericExceptionCaught")
        @JvmStatic
        fun cleanupObsoletePeriodDatabasesInDirectory(databasesDir: File?): Pair<Int, Boolean> {
            if (databasesDir == null || !databasesDir.isDirectory) return 0 to true
            var deletedCount = 0
            var allDeleted = true
            try {
                val obsoleteFiles = databasesDir.listFiles { f ->
                    f.isFile && f.name.startsWith(OBSOLETE_DB_PREFIX)
                } ?: emptyArray()
                for (file in obsoleteFiles) {
                    if (file.delete()) {
                        deletedCount++
                        Log.i(TAG, "Deleted obsolete period summary file: ${file.name}")
                    } else {
                        allDeleted = false
                        Log.w(TAG, "Failed to delete obsolete period summary file: ${file.name}")
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                allDeleted = false
                Log.w(TAG, "Error deleting obsolete PeriodSummaries database files", e)
            }
            return deletedCount to allDeleted
        }

        /**
         * Deletes obsolete `PeriodSummaries*` SQLite files from the app's `databases/` directory
         * (`REQ-PER-056.4`, `REQ-DAT-057.4`). Gated by [SettingsDataStore] unless [force] is `true`.
         */
        @JvmStatic
        @JvmOverloads
        fun cleanupObsoletePeriodDatabases(context: Context, force: Boolean = false): Int {
            val settingsStore = resolveSettingsStore(context)
            val alreadyCleaned = !force && settingsStore?.isPeriodSummariesDbDecommissionedCleanedBlocking() == true
            val databasesDir = if (alreadyCleaned) null else resolveDatabasesDirectory(context)
            if (databasesDir == null) return 0

            val (deletedCount, allDeleted) = cleanupObsoletePeriodDatabasesInDirectory(databasesDir)
            if (allDeleted) {
                settingsStore?.setPeriodSummariesDbDecommissionedCleanedBlocking(true)
            }
            return deletedCount
        }

        /**
         * Launches [cleanupObsoletePeriodDatabases] asynchronously on a background thread without
         * performing synchronous `SettingsDataStore` I/O on the caller/Main thread (`REQ-PER-056.4`, `REQ-DAT-057.4`).
         */
        @JvmStatic
        fun cleanupObsoletePeriodDatabasesAsync(context: Context) {
            val appContext = context.applicationContext ?: context
            Thread({
                runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
                cleanupObsoletePeriodDatabases(appContext, force = false)
            }, "PeriodSummariesCleanup").start()
        }

        @Suppress("TooGenericExceptionCaught")
        private fun resolveSettingsStore(context: Context): SettingsDataStore? = try {
            SettingsDataStore.getInstance(context)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Unable to open SettingsDataStore for obsolete PeriodSummaries cleanup", e)
            null
        }

        @Suppress("TooGenericExceptionCaught")
        private fun resolveDatabasesDirectory(context: Context): File? = try {
            context.applicationInfo?.dataDir
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it, "databases") }
                ?: context.getDatabasePath("$OBSOLETE_DB_PREFIX.db")?.parentFile
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Error resolving databases directory for obsolete PeriodSummaries cleanup", e)
            null
        }
    }
}

private fun WorkoutData.toLongestWorkout(): LongestWorkout = LongestWorkout(
    id = id,
    name = workoutName,
    durationSec = activeTimeSec,
    distanceMeters = totalDistance,
    ascentMeters = ascentMeters
)

/**
 * Maps [WorkoutData] to its period-relevant projection key (`REQ-PER-016.1`, `REQ-STB-020.3`).
 */
internal fun WorkoutData.toPeriodProjectionKey(): PeriodsRepository.PeriodProjectionKey =
    PeriodsRepository.PeriodProjectionKey(
        id = id,
        finished = finished,
        startTimeS = startTimeS,
        activeTimeSec = activeTimeSec,
        totalTimeSec = totalTimeSec,
        totalDistance = totalDistance,
        ascentMeters = ascentMeters,
        sportId = sportId,
        bSportType = bSportType,
        minLat = minLat,
        minLng = minLng,
        maxLat = maxLat,
        maxLng = maxLng,
        polylineHash = mapPolyline.hashCode()
    )
