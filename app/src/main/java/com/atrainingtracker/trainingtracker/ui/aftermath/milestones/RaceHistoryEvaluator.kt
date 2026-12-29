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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import androidx.compose.runtime.Immutable
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Official distance buckets supported by Race History Evaluation (`REQ-REV-020.1`, `ATT-9027`, `ATT-10031`).
 */
enum class RaceDistanceBucket(
    val categoryKey: String,
    val standardDistanceMeters: Double?
) {
    CAT_5K(RaceDistanceCategory.CAT_5K, RaceDistanceCategory.DIST_5K_M),
    CAT_10K(RaceDistanceCategory.CAT_10K, RaceDistanceCategory.DIST_10K_M),
    CAT_HALF_MARATHON(RaceDistanceCategory.CAT_HALF_MARATHON, RaceDistanceCategory.DIST_HALF_MARATHON_M),
    CAT_MARATHON(RaceDistanceCategory.CAT_MARATHON, RaceDistanceCategory.DIST_MARATHON_M),
    CAT_40K_TT(RaceDistanceCategory.CAT_40K_TT, RaceDistanceCategory.DIST_40K_M),
    CAT_100K(RaceDistanceCategory.CAT_100K, RaceDistanceCategory.DIST_100K_M),
    CAT_150K(RaceDistanceCategory.CAT_150K, RaceDistanceCategory.DIST_150K_M),
    CAT_200K(RaceDistanceCategory.CAT_200K, RaceDistanceCategory.DIST_200K_M),
    CAT_TRI_SPRINT(RaceDistanceCategory.CAT_TRI_SPRINT, RaceDistanceCategory.DIST_TRI_SPRINT_TOTAL_M),
    CAT_TRI_OLYMPIC(RaceDistanceCategory.CAT_TRI_OLYMPIC, RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M),
    CAT_TRI_MIDDLE_70_3(RaceDistanceCategory.CAT_TRI_MIDDLE_70_3, RaceDistanceCategory.DIST_TRI_MIDDLE_TOTAL_M),
    CAT_TRI_FULL(RaceDistanceCategory.CAT_TRI_FULL, RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M),
    CAT_CUSTOM(RaceDistanceCategory.CAT_CUSTOM, null);

    val isStandard: Boolean get() = standardDistanceMeters != null

    companion object {
        val STANDARD_BUCKETS: List<RaceDistanceBucket> = entries.filter { it.isStandard }
    }
}

/**
 * Primary Y-axis metric plotted in the Official Performance Progression chart (`REQ-REV-020.2`).
 */
enum class RacePerformancePlotMode {
    OFFICIAL_TIME,
    OFFICIAL_PACE,
    OFFICIAL_SPEED
}

/**
 * Display mode for the Placement Progression chart (`REQ-REV-020.3`).
 */
enum class RacePlacementMode {
    PERCENTILE,
    RANK
}

/**
 * Fully normalized, unit-formatted race entry used across charts, career summaries, and drill-down rows.
 */
@Immutable
data class EvaluatedRaceEntry(
    val entryKey: String,
    val raceResultId: Long,
    val workoutId: Long?,
    val sportType: RaceSportType,
    val eventName: String,
    val epochSec: Long,
    val displayDate: String,
    val axisDateLabel: String,
    val distanceBucket: RaceDistanceBucket,
    val officialDistanceM: Double?,
    val formattedDistance: String,
    val customDistanceKey: String?,
    val officialTimeMs: Long?,
    val formattedTime: String,
    val officialSpeedMps: Double?,
    val officialPaceMinPerUnit: Double?,
    val officialSpeedUserUnit: Double?,
    val formattedPaceOrSpeed: String,
    val isPaceMetric: Boolean,
    val placeOverall: Int?,
    val totalFinishers: Int?,
    val overallPercentilePct: Double?,
    val ageGroup: String?,
    val placeAgeGroup: Int?,
    val totalAgeGroupFinishers: Int?,
    val ageGroupPercentilePct: Double?,
    val isOverallPodium: Boolean,
    val isAgeGroupPodium: Boolean,
    val isPr: Boolean = false,
    val triathlonSplits: TriathlonSplits? = null
)

/**
 * Personal Best record for a standard official distance category (`REQ-REV-020.1`, `REQ-REV-027.3`).
 */
@Immutable
data class StandardDistancePr(
    val bucket: RaceDistanceBucket,
    val sportType: RaceSportType,
    val formattedTime: String,
    val formattedPaceOrSpeed: String,
    val eventName: String,
    val displayDate: String,
    val workoutId: Long?
)

/**
 * Career-level Race Summary totals scoped to the active sport filter (`REQ-REV-020.1.2`,
 * `ATT-10737`).
 */
@Immutable
data class RaceCareerSummary(
    val totalRaces: Int = 0,
    val overallPodiums: Int = 0,
    val ageGroupPodiums: Int = 0,
    val standardPrs: List<StandardDistancePr> = emptyList(),
    val selectedSport: RaceSportType? = null,
    val bestOverallPlace: Int? = null,
    val bestOverallPercentilePct: Double? = null,
    val bestAgeGroupPlace: Int? = null,
    val seasonCount: Int = 0
)

/**
 * Optional distance chip option shown when `Custom` distance contains multiple distinct lengths.
 */
@Immutable
data class CustomDistanceOption(
    val key: String,
    val label: String,
    val count: Int,
    val sortMeters: Double
)

/**
 * Single plotted point on the Official Time / Pace / Speed Progression chart.
 */
@Immutable
data class RacePerformancePoint(
    val entry: EvaluatedRaceEntry,
    val normalizedX: Float,
    val normalizedY: Float,
    val isPr: Boolean,
    val isClampedOutlier: Boolean = false,
    val metricTimeMs: Long? = entry.officialTimeMs,
    val formattedMetricTime: String = entry.formattedTime,
    val formattedLegPaceOrSpeed: String = ""
)

/**
 * Complete series ready for AMOLED-safe Canvas rendering of Official Time or Official Pace/Speed.
 */
@Immutable
data class RacePerformanceSeries(
    val plotMode: RacePerformancePlotMode,
    val points: List<RacePerformancePoint>,
    val prEntryKey: String?,
    val yAxisTopLabel: String = "",
    val yAxisMidLabel: String = "",
    val yAxisBottomLabel: String = "",
    val xAxisStartLabel: String = "",
    val xAxisEndLabel: String = "",
    val triathlonDiscipline: TriathlonTrendDiscipline = TriathlonTrendDiscipline.TOTAL,
    val xAxisTicks: List<ChartAxisTick> = emptyList(),
    val minEpochSec: Long? = null,
    val maxEpochSec: Long? = null
) {
    val isEmpty: Boolean get() = points.isEmpty()
    val isSinglePoint: Boolean get() = points.size == 1
}

/**
 * Single plotted point on either the Overall or Age-Group placement curve.
 */
@Immutable
data class RacePlacementPoint(
    val entry: EvaluatedRaceEntry,
    val normalizedX: Float,
    val normalizedY: Float,
    val rawValue: Double,
    val isPodium: Boolean,
    val isClampedOutlier: Boolean = false
)

/**
 * Dual-series (Overall + Age Group) placement progression model in Rank or Top-% mode.
 */
@Immutable
data class RacePlacementSeries(
    val mode: RacePlacementMode,
    val overallPoints: List<RacePlacementPoint>,
    val ageGroupPoints: List<RacePlacementPoint>,
    val omittedMissingDenominatorCount: Int = 0,
    val yAxisTopLabel: String = "",
    val yAxisMidLabel: String = "",
    val yAxisBottomLabel: String = "",
    val xAxisStartLabel: String = "",
    val xAxisEndLabel: String = "",
    val xAxisTicks: List<ChartAxisTick> = emptyList(),
    val minEpochSec: Long? = null,
    val maxEpochSec: Long? = null
) {
    val isEmpty: Boolean get() = overallPoints.isEmpty() && ageGroupPoints.isEmpty()
    val totalUniqueRaceCount: Int
        get() = (overallPoints.map { it.entry.entryKey } + ageGroupPoints.map { it.entry.entryKey })
            .toSet().size
}

/**
 * Aggregated evaluation state produced for the currently selected sport, distance bucket,
 * custom distance filter, and placement mode.
 */
@Immutable
data class RaceHistoryEvaluation(
    val allActiveEntries: List<EvaluatedRaceEntry>,
    val availableSports: List<RaceSportType>,
    val selectedSport: RaceSportType,
    val availableBuckets: List<RaceDistanceBucket>,
    val selectedBucket: RaceDistanceBucket,
    val customDistanceOptions: List<CustomDistanceOption>,
    val selectedCustomDistanceKey: String?,
    val careerSummary: RaceCareerSummary,
    val filteredEntries: List<EvaluatedRaceEntry>,
    val performanceSeries: RacePerformanceSeries,
    val placementSeries: RacePlacementSeries,
    val supportsTriathlonSplitTrends: Boolean = false,
    val selectedTriathlonDiscipline: TriathlonTrendDiscipline = TriathlonTrendDiscipline.TOTAL
)

/**
 * Pure-JVM Race History Evaluation & multi-season trend math engine (`REQ-REV-020`, `REQ-REV-027.3`).
 *
 * Decoupled from Android Context, SQLite, and Compose Canvas dependencies for fast deterministic
 * unit testing across both [MyUnits.METRIC] and [MyUnits.IMPERIAL].
 */
object RaceHistoryEvaluator {

    private const val METERS_PER_KM = 1_000.0
    private const val MS_PER_SECOND = 1_000.0
    private const val MS_PER_MINUTE = 60_000.0
    private const val MS_PER_HOUR = 3_600_000.0
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L
    private const val PODIUM_MAX_RANK = 3

    /** Canonical sport chip order: specific sports first, `Other` strictly far right (`Design Guidelines §1.2`). */
    val CANONICAL_SPORT_ORDER: List<RaceSportType> = RaceSportType.CANONICAL_ORDER

    private val ISO_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val DISPLAY_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.US)

    /**
     * Resolves the smart default [RacePlacementMode] for [entries] (`REQ-REV-020.3.1`, `ATT-10736`):
     * defaults to [RacePlacementMode.RANK] whenever `Top %` has `< 2` plottable races and `Rank #`
     * has `>= 2` plottable races; otherwise defaults to [RacePlacementMode.PERCENTILE].
     */
    fun resolveDefaultPlacementMode(entries: List<EvaluatedRaceEntry>): RacePlacementMode {
        val percentileCount = entries.count {
            it.overallPercentilePct != null || it.ageGroupPercentilePct != null
        }
        val rankCount = entries.count {
            it.placeOverall != null || it.placeAgeGroup != null
        }
        return if (percentileCount < 2 && rankCount >= 2) {
            RacePlacementMode.RANK
        } else {
            RacePlacementMode.PERCENTILE
        }
    }

    /**
     * Evaluates all race results against active [workouts], applying sport/distance/custom filters
     * and computing career summary, performance progression, and placement progression series.
     *
     * When [placementMode] is `null`, automatically resolves the smart default via
     * [resolveDefaultPlacementMode].
     */
    private data class ResolvedFilterScope(
        val availableSports: List<RaceSportType>,
        val selectedSport: RaceSportType,
        val availableBuckets: List<RaceDistanceBucket>,
        val selectedBucket: RaceDistanceBucket,
        val customOptions: List<CustomDistanceOption>,
        val selectedCustomKey: String?,
        val scopedEntries: List<EvaluatedRaceEntry>
    )

    private fun resolveFilterScope(
        activeEntries: List<EvaluatedRaceEntry>,
        selectedSport: RaceSportType?,
        selectedBucket: RaceDistanceBucket?,
        selectedCustomDistanceKey: String?
    ): ResolvedFilterScope {
        val availableSports = CANONICAL_SPORT_ORDER.filter { sport -> activeEntries.any { it.sportType == sport } }
        val resolvedSport = resolveSelectedSport(selectedSport, availableSports)
        val sportEntries = activeEntries.filter { it.sportType == resolvedSport }
        val availableBuckets = RaceDistanceBucket.entries.filter { bucket ->
            sportEntries.any { it.distanceBucket == bucket }
        }
        val resolvedBucket = resolveSelectedBucket(selectedBucket, availableBuckets, resolvedSport)
        val bucketEntries = sportEntries.filter { it.distanceBucket == resolvedBucket }
        val customOptions = if (resolvedBucket == RaceDistanceBucket.CAT_CUSTOM) {
            buildCustomDistanceOptions(bucketEntries)
        } else {
            emptyList()
        }
        val resolvedCustomKey = selectedCustomDistanceKey?.takeIf { key ->
            resolvedBucket == RaceDistanceBucket.CAT_CUSTOM && customOptions.any { it.key == key }
        }
        val scopedEntries = resolvedCustomKey?.let { key ->
            bucketEntries.filter { it.customDistanceKey == key }
        } ?: bucketEntries
        return ResolvedFilterScope(
            availableSports, resolvedSport, availableBuckets, resolvedBucket,
            customOptions, resolvedCustomKey, scopedEntries
        )
    }

    fun evaluate(
        raceResults: List<RaceResult>,
        workouts: List<WorkoutData>,
        selectedSport: RaceSportType? = null,
        selectedBucket: RaceDistanceBucket? = null,
        selectedCustomDistanceKey: String? = null,
        placementMode: RacePlacementMode? = null,
        unit: MyUnits = MyUnits.METRIC,
        locale: Locale = Locale.getDefault(),
        triathlonDiscipline: TriathlonTrendDiscipline = TriathlonTrendDiscipline.TOTAL
    ): RaceHistoryEvaluation {
        val activeEntries = resolveActiveRaceEntries(raceResults, workouts, unit, locale)
        val scope = resolveFilterScope(activeEntries, selectedSport, selectedBucket, selectedCustomDistanceKey)
        val isDistanceScoped = scope.selectedCustomKey != null || scope.customOptions.size <= 1
        val prEntryKey = findPersonalBestEntryKey(
            entries = scope.scopedEntries,
            bucket = scope.selectedBucket,
            sportType = scope.selectedSport,
            isDistanceScoped = isDistanceScoped
        )
        val markedEntries = scope.scopedEntries.map { it.copy(isPr = it.entryKey == prEntryKey) }
        val supportsSplitTrends = RaceHistoryChartMath.supportsTriathlonSplitTrends(scope.selectedSport, markedEntries)
        val resolvedDiscipline = if (supportsSplitTrends) triathlonDiscipline else TriathlonTrendDiscipline.TOTAL
        val performanceSeries = buildPerformanceSeries(
            PerformanceSeriesInput(
                entries = markedEntries,
                bucket = scope.selectedBucket,
                sportType = scope.selectedSport,
                overallPrEntryKey = prEntryKey,
                isDistanceScoped = isDistanceScoped,
                discipline = resolvedDiscipline,
                unit = unit,
                locale = locale
            )
        )
        val placementSeries = buildPlacementSeries(
            markedEntries,
            placementMode ?: resolveDefaultPlacementMode(markedEntries),
            locale
        )
        return RaceHistoryEvaluation(
            allActiveEntries = activeEntries,
            availableSports = scope.availableSports,
            selectedSport = scope.selectedSport,
            availableBuckets = scope.availableBuckets,
            selectedBucket = scope.selectedBucket,
            customDistanceOptions = scope.customOptions,
            selectedCustomDistanceKey = scope.selectedCustomKey,
            careerSummary = buildCareerSummary(activeEntries, scope.selectedSport),
            filteredEntries = markedEntries.sortedWith(
                compareByDescending<EvaluatedRaceEntry> { it.epochSec }.thenByDescending { it.entryKey }
            ),
            performanceSeries = performanceSeries,
            placementSeries = placementSeries,
            supportsTriathlonSplitTrends = supportsSplitTrends,
            selectedTriathlonDiscipline = resolvedDiscipline
        )
    }

    /** Backwards-compatible overload accepting [BSportType] directly. */
    fun evaluate(
        raceResults: List<RaceResult>,
        workouts: List<WorkoutData>,
        selectedSport: BSportType,
        selectedBucket: RaceDistanceBucket? = null,
        selectedCustomDistanceKey: String? = null,
        placementMode: RacePlacementMode? = null,
        unit: MyUnits = MyUnits.METRIC,
        locale: Locale = Locale.getDefault(),
        triathlonDiscipline: TriathlonTrendDiscipline = TriathlonTrendDiscipline.TOTAL
    ): RaceHistoryEvaluation = evaluate(
        raceResults = raceResults,
        workouts = workouts,
        selectedSport = RaceSportType.fromBSportType(selectedSport),
        selectedBucket = selectedBucket,
        selectedCustomDistanceKey = selectedCustomDistanceKey,
        placementMode = placementMode,
        unit = unit,
        locale = locale,
        triathlonDiscipline = triathlonDiscipline
    )

    private data class RaceVelocityMetrics(
        val speedMps: Double?,
        val paceMinPerUnit: Double?,
        val speedUserUnit: Double?,
        val formattedPaceOrSpeed: String,
        val isPace: Boolean
    )

    /**
     * Resolves active race results (excluding results whose linked workout has `race == false`)
     * into chronologically sorted [EvaluatedRaceEntry] records.
     */
    fun resolveActiveRaceEntries(
        raceResults: List<RaceResult>,
        workouts: List<WorkoutData>,
        unit: MyUnits = MyUnits.METRIC,
        locale: Locale = Locale.getDefault()
    ): List<EvaluatedRaceEntry> {
        val workoutsById = workouts.associateBy { it.id }
        val paceFormatter = PaceFormatter()
        val speedFormatter = SpeedFormatter()

        return raceResults.mapIndexedNotNull { index, result ->
            val linkedWorkout = result.workoutId?.let { workoutsById[it] }
            if (linkedWorkout != null && !linkedWorkout.race) {
                null
            } else {
                buildActiveRaceEntry(
                    index = index,
                    result = result,
                    linkedWorkout = linkedWorkout,
                    unit = unit,
                    locale = locale,
                    paceFormatter = paceFormatter,
                    speedFormatter = speedFormatter
                )
            }
        }.sortedWith(compareBy<EvaluatedRaceEntry> { it.epochSec }.thenBy { it.entryKey })
    }

    private fun buildActiveRaceEntry(
        index: Int,
        result: RaceResult,
        linkedWorkout: WorkoutData?,
        unit: MyUnits,
        locale: Locale,
        paceFormatter: PaceFormatter,
        speedFormatter: SpeedFormatter
    ): EvaluatedRaceEntry {
        val sportType = parseSportType(result.bSport, linkedWorkout?.bSportType)
        val bucket = resolveDistanceBucket(result.distanceCategory, result.officialDistanceM, sportType)
        val distanceM = resolveOfficialDistanceMeters(result.officialDistanceM, bucket)
        val timeMs = result.officialTimeMs?.takeIf { it > 0L }
        val velocity = computeRaceVelocityMetrics(
            sportType, distanceM, timeMs, unit, locale, paceFormatter, speedFormatter
        )
        val (epochSec, displayDate, axisDateLabel) = resolveDateInfo(result.raceDate, linkedWorkout, locale)
        val eventName = result.eventName?.trim().takeUnless { it.isNullOrEmpty() }
            ?: linkedWorkout?.workoutName?.trim().takeUnless { it.isNullOrEmpty() }
            ?: displayDate
        val overallPlace = result.placeOverall?.takeIf { it > 0 }
        val totalFinishers = result.totalFinishers?.takeIf { it > 0 }
        val agPlace = result.placeAgeGroup?.takeIf { it > 0 }
        val totalAgFinishers = result.totalAgeGroupFinishers?.takeIf { it > 0 }
        val customKey = distanceM?.takeIf { bucket == RaceDistanceBucket.CAT_CUSTOM }
            ?.let { buildCustomDistanceKey(it, unit, locale) }
        return EvaluatedRaceEntry(
            entryKey = resolveRaceEntryKey(result, index),
            raceResultId = result.id,
            workoutId = result.workoutId,
            sportType = sportType,
            eventName = eventName,
            epochSec = epochSec,
            displayDate = displayDate,
            axisDateLabel = axisDateLabel,
            distanceBucket = bucket,
            officialDistanceM = distanceM,
            formattedDistance = distanceM?.let { formatOfficialDistance(it, unit, locale) } ?: "--",
            customDistanceKey = customKey,
            officialTimeMs = timeMs,
            formattedTime = timeMs?.let { formatOfficialTimeMs(it) } ?: "--",
            officialSpeedMps = velocity.speedMps,
            officialPaceMinPerUnit = velocity.paceMinPerUnit,
            officialSpeedUserUnit = velocity.speedUserUnit,
            formattedPaceOrSpeed = velocity.formattedPaceOrSpeed,
            isPaceMetric = velocity.isPace,
            placeOverall = overallPlace,
            totalFinishers = totalFinishers,
            overallPercentilePct = calculatePercentile(overallPlace, totalFinishers),
            ageGroup = result.ageGroup?.trim().takeUnless { it.isNullOrEmpty() },
            placeAgeGroup = agPlace,
            totalAgeGroupFinishers = totalAgFinishers,
            ageGroupPercentilePct = calculatePercentile(agPlace, totalAgFinishers),
            isOverallPodium = overallPlace != null && overallPlace in 1..PODIUM_MAX_RANK,
            isAgeGroupPodium = agPlace != null && agPlace in 1..PODIUM_MAX_RANK,
            triathlonSplits = result.triathlonSplits?.takeIf { it.hasAnySplit() }
        )
    }

    private fun computeRaceVelocityMetrics(
        sportType: RaceSportType,
        distanceM: Double?,
        timeMs: Long?,
        unit: MyUnits,
        locale: Locale,
        paceFormatter: PaceFormatter,
        speedFormatter: SpeedFormatter
    ): RaceVelocityMetrics {
        val isPace = sportType == RaceSportType.RUN
        val unitMeters = if (unit == MyUnits.IMPERIAL) BANALService.METER_PER_MILE else METERS_PER_KM
        val validMetrics = distanceM != null && timeMs != null && distanceM > 0.0 && timeMs > 0L
        val speedMps = if (validMetrics) distanceM / (timeMs / MS_PER_SECOND) else null
        val paceMinPerUnit = if (validMetrics) {
            (timeMs / MS_PER_MINUTE) / (distanceM / unitMeters)
        } else {
            null
        }
        val speedUserUnit = if (validMetrics) {
            (distanceM / unitMeters) / (timeMs / MS_PER_HOUR)
        } else {
            null
        }
        val formatted = when {
            sportType == RaceSportType.TRIATHLON -> ""
            isPace && paceMinPerUnit != null -> paceFormatter.formatPaceMinutesWithUnits(paceMinPerUnit, unit)
            !isPace && speedUserUnit != null -> speedFormatter.formatUserUnitWithUnits(speedUserUnit, unit, locale)
            else -> "--"
        }
        return RaceVelocityMetrics(speedMps, paceMinPerUnit, speedUserUnit, formatted, isPace)
    }

    private fun resolveRaceEntryKey(result: RaceResult, index: Int): String = when {
        result.id > 0L -> "rr_${result.id}"
        result.workoutId != null -> "w_${result.workoutId}"
        else -> "idx_$index"
    }

    /**
     * Computes `place / totalFinishers * 100.0`, returning `null` when either field is missing,
     * non-positive, or `totalFinishers < place` (invalid denominator).
     */
    fun calculatePercentile(place: Int?, totalFinishers: Int?): Double? {
        if (place == null || totalFinishers == null) return null
        if (place <= 0 || totalFinishers <= 0 || totalFinishers < place) return null
        return (place.toDouble() / totalFinishers.toDouble()) * 100.0
    }

    /**
     * Formats an official finish duration in milliseconds into concise `M:SS` or `H:MM:SS`.
     */
    fun formatOfficialTimeMs(timeMs: Long): String {
        if (timeMs <= 0L) return "--"
        val totalSec = ((timeMs + 500L) / 1_000L).coerceAtLeast(1L)
        val hours = totalSec / SECONDS_PER_HOUR
        val minutes = (totalSec % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = totalSec % SECONDS_PER_MINUTE
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    /**
     * Formats an official distance in meters cleanly for the user's [unit] preference via
     * canonical [DistanceFormatter.formatOfficialWithUnits] (`REQ-UI-2809.1`).
     */
    fun formatOfficialDistance(
        meters: Double,
        unit: MyUnits,
        locale: Locale = Locale.getDefault()
    ): String = DistanceFormatter().formatOfficialWithUnits(meters = meters, unit = unit, locale = locale)

    /**
     * Maps stored `RaceResults.distance_category` (or sport-aware inferred official meters) to
     * [RaceDistanceBucket]. Preserves all legacy stored category keys across sports (`ATT-10031`).
     */
    fun resolveDistanceBucket(
        rawCategory: String?,
        officialDistanceM: Double?,
        sportType: RaceSportType = RaceSportType.RUN
    ): RaceDistanceBucket {
        val normalized = rawCategory?.trim()?.uppercase(Locale.US)?.replace(' ', '_')
        return when (normalized) {
            RaceDistanceCategory.CAT_5K, "5KM" -> RaceDistanceBucket.CAT_5K
            RaceDistanceCategory.CAT_10K, "10KM" -> RaceDistanceBucket.CAT_10K
            RaceDistanceCategory.CAT_HALF_MARATHON, "HALF", "HM", "21K", "21.1K" ->
                RaceDistanceBucket.CAT_HALF_MARATHON
            RaceDistanceCategory.CAT_MARATHON, "42K", "42.2K" -> RaceDistanceBucket.CAT_MARATHON
            RaceDistanceCategory.CAT_40K_TT, "40K", "40KM", "40KM_TT" -> RaceDistanceBucket.CAT_40K_TT
            RaceDistanceCategory.CAT_100K, "100KM" -> RaceDistanceBucket.CAT_100K
            RaceDistanceCategory.CAT_150K, "150KM" -> RaceDistanceBucket.CAT_150K
            RaceDistanceCategory.CAT_200K, "200KM" -> RaceDistanceBucket.CAT_200K
            RaceDistanceCategory.CAT_TRI_SPRINT, "SPRINT_TRIATHLON" -> RaceDistanceBucket.CAT_TRI_SPRINT
            RaceDistanceCategory.CAT_TRI_OLYMPIC, "OLYMPIC_TRIATHLON" -> RaceDistanceBucket.CAT_TRI_OLYMPIC
            RaceDistanceCategory.CAT_TRI_MIDDLE_70_3, "70.3", "HALF_IRONMAN", "MIDDLE_TRIATHLON" ->
                RaceDistanceBucket.CAT_TRI_MIDDLE_70_3
            RaceDistanceCategory.CAT_TRI_FULL, "140.6", "IRONMAN", "FULL_TRIATHLON", "LONG_TRIATHLON" ->
                RaceDistanceBucket.CAT_TRI_FULL
            RaceDistanceCategory.CAT_CUSTOM -> RaceDistanceBucket.CAT_CUSTOM
            else -> inferRaceDistanceBucket(officialDistanceM, sportType)
        }
    }

    fun resolveDistanceBucket(
        rawCategory: String?,
        officialDistanceM: Double?,
        sportType: BSportType
    ): RaceDistanceBucket = resolveDistanceBucket(
        rawCategory = rawCategory,
        officialDistanceM = officialDistanceM,
        sportType = RaceSportType.fromBSportType(sportType)
    )

    /**
     * Resolves nearest plotted point on a canvas for touch inspection (`Design Guidelines §2.2`).
     */
    fun <T> findNearestNormalizedPoint(
        points: List<T>,
        normalizedX: (T) -> Float,
        normalizedY: (T) -> Float,
        touchX: Float,
        touchY: Float,
        plotWidthPx: Float,
        plotHeightPx: Float,
        maxDistancePx: Float
    ): T? {
        if (points.isEmpty() || plotWidthPx <= 0f || plotHeightPx <= 0f) return null
        var best: T? = null
        var bestDist = Float.MAX_VALUE
        for (p in points) {
            val px = normalizedX(p) * plotWidthPx
            val py = (1f - normalizedY(p)) * plotHeightPx
            val dist = hypot((touchX - px).toDouble(), (touchY - py).toDouble()).toFloat()
            if (dist <= maxDistancePx && dist < bestDist) {
                bestDist = dist
                best = p
            }
        }
        return best
    }

    internal fun computeScalingBounds(sortedValues: List<Double>): Triple<Double, Double, Boolean> {
        if (sortedValues.isEmpty()) return Triple(0.0, 0.0, false)
        val rawMin = sortedValues.first()
        val rawMax = sortedValues.last()
        if (sortedValues.size >= 4) {
            val q1 = percentileValue(sortedValues, 0.25)
            val q3 = percentileValue(sortedValues, 0.75)
            val iqr = q3 - q1
            if (iqr > 0.0) {
                val lower = maxOf(rawMin, q1 - 1.5 * iqr)
                val upper = minOf(rawMax, q3 + 1.5 * iqr)
                if (upper > lower) {
                    return Triple(lower, upper, true)
                }
            }
        }
        return Triple(rawMin, rawMax, false)
    }

    private fun percentileValue(sortedValues: List<Double>, p: Double): Double {
        val n = sortedValues.size
        if (n == 0) return 0.0
        if (n == 1) return sortedValues[0]
        val k = (p * (n - 1)).coerceIn(0.0, (n - 1).toDouble())
        val i = k.toInt()
        val f = k - i
        return if (i >= n - 1) {
            sortedValues[n - 1]
        } else {
            (1.0 - f) * sortedValues[i] + f * sortedValues[i + 1]
        }
    }

    private fun resolveOfficialDistanceMeters(rawDistanceM: Double?, bucket: RaceDistanceBucket): Double? {
        if (rawDistanceM != null && rawDistanceM.isFinite() && rawDistanceM > 0.0) {
            return rawDistanceM
        }
        return bucket.standardDistanceMeters
    }

    private fun parseSportType(rawSport: String?, fallback: BSportType?): RaceSportType =
        RaceSportType.fromStorageKey(rawSport, fallback)

    private fun resolveDateInfo(
        rawRaceDate: String?,
        linkedWorkout: WorkoutData?,
        locale: Locale
    ): Triple<Long, String, String> {
        val axisFmt = DateTimeFormatter.ofPattern("MMM yy", locale)
        val parsedDate = parseLocalDate(rawRaceDate)
        if (parsedDate != null) {
            val epochSec = parsedDate.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
            return Triple(
                epochSec,
                parsedDate.format(DISPLAY_DATE_FORMATTER),
                parsedDate.format(axisFmt)
            )
        }
        if (linkedWorkout != null) {
            val localDate = linkedWorkout.localDateTime.toLocalDate()
            return Triple(
                linkedWorkout.startTimeS,
                linkedWorkout.formattedDate.ifBlank { localDate.format(DISPLAY_DATE_FORMATTER) },
                localDate.format(axisFmt)
            )
        }
        return Triple(0L, rawRaceDate?.trim().orEmpty().ifBlank { "--" }, "--")
    }

    private fun parseLocalDate(raw: String?): LocalDate? {
        val trimmed = raw?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        val isoPrefix = if (trimmed.length >= 10) trimmed.substring(0, 10) else trimmed
        runCatching { return LocalDate.parse(isoPrefix, ISO_DATE_FORMATTER) }
        runCatching { return LocalDate.parse(isoPrefix, DISPLAY_DATE_FORMATTER) }
        runCatching {
            val epochSec = trimmed.toLong()
            return Instant.ofEpochSecond(epochSec).atZone(ZoneOffset.UTC).toLocalDate()
        }
        return null
    }

    private fun buildCustomDistanceKey(meters: Double, unit: MyUnits, locale: Locale): String {
        if (!meters.isFinite() || meters <= 0.0) return "--"
        // Preserve sub-kilometer sprint/track distances (e.g. 200 m, 400 m, 800 m) without collapsing to 0
        if (meters < METERS_PER_KM) {
            val quantizedMeters = if (meters < 100.0) {
                meters.roundToInt().coerceAtLeast(1).toDouble()
            } else {
                ((meters / 50.0).roundToInt().coerceAtLeast(1) * 50.0)
            }
            return formatOfficialDistance(quantizedMeters, unit, locale)
        }
        val unitMeters = if (unit == MyUnits.IMPERIAL) BANALService.METER_PER_MILE else METERS_PER_KM
        val inUnits = meters / unitMeters
        val quantized = ((inUnits * 2.0).roundToInt().coerceAtLeast(1)) / 2.0
        val quantizedMeters = quantized * unitMeters
        return formatOfficialDistance(quantizedMeters, unit, locale)
    }

    private fun buildCustomDistanceOptions(entries: List<EvaluatedRaceEntry>): List<CustomDistanceOption> {
        val grouped = entries
            .filter { it.customDistanceKey != null && it.officialDistanceM != null }
            .groupBy { it.customDistanceKey!! }
        return grouped.map { (key, list) ->
            CustomDistanceOption(
                key = key,
                label = key,
                count = list.size,
                sortMeters = list.mapNotNull { it.officialDistanceM }.average()
            )
        }.sortedBy { it.sortMeters }
    }

    private fun findPersonalBestEntryKey(
        entries: List<EvaluatedRaceEntry>,
        bucket: RaceDistanceBucket,
        sportType: RaceSportType,
        isDistanceScoped: Boolean
    ): String? {
        if (entries.isEmpty()) return null
        return when {
            bucket.isStandard -> entries
                .filter { it.officialTimeMs != null && it.officialTimeMs > 0L }
                .minWithOrNull(compareBy<EvaluatedRaceEntry> { it.officialTimeMs!! }.thenBy { it.epochSec })
                ?.entryKey
            sportType == RaceSportType.TRIATHLON -> if (isDistanceScoped) {
                entries
                    .filter { it.officialTimeMs != null && it.officialTimeMs > 0L }
                    .minWithOrNull(compareBy<EvaluatedRaceEntry> { it.officialTimeMs!! }.thenBy { it.epochSec })
                    ?.entryKey
            } else {
                null
            }
            else -> entries
                .filter { it.officialSpeedMps != null && it.officialSpeedMps > 0.0 }
                .minWithOrNull(compareByDescending<EvaluatedRaceEntry> { it.officialSpeedMps!! }.thenBy { it.epochSec })
                ?.entryKey
        }
    }

    private fun buildCareerSummary(
        allActiveEntries: List<EvaluatedRaceEntry>,
        selectedSport: RaceSportType
    ): RaceCareerSummary {
        if (allActiveEntries.isEmpty()) return RaceCareerSummary()
        val sportEntries = allActiveEntries.filter { it.sportType == selectedSport }
            .ifEmpty { allActiveEntries }
        val prs = RaceDistanceBucket.STANDARD_BUCKETS.mapNotNull { bucket ->
            val best = sportEntries
                .filter { it.distanceBucket == bucket && it.officialTimeMs != null && it.officialTimeMs > 0L }
                .minWithOrNull(compareBy<EvaluatedRaceEntry> { it.officialTimeMs!! }.thenBy { it.epochSec })
                ?: return@mapNotNull null
            StandardDistancePr(
                bucket = bucket,
                sportType = best.sportType,
                formattedTime = best.formattedTime,
                formattedPaceOrSpeed = best.formattedPaceOrSpeed,
                eventName = best.eventName,
                displayDate = best.displayDate,
                workoutId = best.workoutId
            )
        }
        val distinctSeasons = sportEntries
            .asSequence()
            .filter { it.epochSec > 0L }
            .map { Instant.ofEpochSecond(it.epochSec).atZone(ZoneOffset.UTC).year }
            .toSet()
            .size
        return RaceCareerSummary(
            totalRaces = sportEntries.size,
            overallPodiums = sportEntries.count { it.isOverallPodium },
            ageGroupPodiums = sportEntries.count { it.isAgeGroupPodium },
            standardPrs = prs,
            selectedSport = selectedSport,
            bestOverallPlace = sportEntries.mapNotNull { it.placeOverall }.minOrNull(),
            bestOverallPercentilePct = sportEntries.mapNotNull { it.overallPercentilePct }.minOrNull(),
            bestAgeGroupPlace = sportEntries.mapNotNull { it.placeAgeGroup }.minOrNull(),
            seasonCount = distinctSeasons
        )
    }

    private fun resolveSelectedSport(
        selectedSport: RaceSportType?,
        availableSports: List<RaceSportType>
    ): RaceSportType = when {
        selectedSport != null && selectedSport in availableSports -> selectedSport
        availableSports.isNotEmpty() -> availableSports.first()
        else -> selectedSport ?: RaceSportType.RUN
    }

    private fun resolveSelectedBucket(
        selectedBucket: RaceDistanceBucket?,
        availableBuckets: List<RaceDistanceBucket>,
        resolvedSport: RaceSportType
    ): RaceDistanceBucket = when {
        selectedBucket != null && selectedBucket in availableBuckets -> selectedBucket
        availableBuckets.isNotEmpty() -> availableBuckets.first()
        selectedBucket != null -> selectedBucket
        resolvedSport == RaceSportType.BIKE -> RaceDistanceBucket.CAT_100K
        resolvedSport == RaceSportType.RUN -> RaceDistanceBucket.CAT_10K
        resolvedSport == RaceSportType.TRIATHLON -> RaceDistanceBucket.CAT_TRI_OLYMPIC
        else -> RaceDistanceBucket.CAT_CUSTOM
    }

    private fun buildPlacementSeries(
        entries: List<EvaluatedRaceEntry>,
        mode: RacePlacementMode,
        locale: Locale
    ): RacePlacementSeries {
        val chronological = entries
            .sortedWith(compareBy<EvaluatedRaceEntry> { it.epochSec }.thenBy { it.entryKey })
        if (chronological.isEmpty()) {
            return RacePlacementSeries(
                mode = mode,
                overallPoints = emptyList(),
                ageGroupPoints = emptyList()
            )
        }

        val overallValues = mutableListOf<Pair<EvaluatedRaceEntry, Double>>()
        val agValues = mutableListOf<Pair<EvaluatedRaceEntry, Double>>()
        var omittedDenominators = 0

        for (entry in chronological) {
            when (mode) {
                RacePlacementMode.PERCENTILE -> {
                    val ovPct = entry.overallPercentilePct
                    val agPct = entry.ageGroupPercentilePct
                    if (ovPct != null) overallValues.add(entry to ovPct)
                    if (agPct != null) agValues.add(entry to agPct)
                    val hadPlacementWithoutDenominator =
                        (entry.placeOverall != null && ovPct == null) ||
                            (entry.placeAgeGroup != null && agPct == null)
                    if (hadPlacementWithoutDenominator) {
                        omittedDenominators++
                    }
                }
                RacePlacementMode.RANK -> {
                    if (entry.placeOverall != null) overallValues.add(entry to entry.placeOverall.toDouble())
                    if (entry.placeAgeGroup != null) agValues.add(entry to entry.placeAgeGroup.toDouble())
                }
            }
        }

        val allValues = (overallValues.map { it.second } + agValues.map { it.second }).sorted()
        if (allValues.isEmpty()) {
            return RacePlacementSeries(
                mode = mode,
                overallPoints = emptyList(),
                ageGroupPoints = emptyList(),
                omittedMissingDenominatorCount = omittedDenominators
            )
        }

        val participatingEntries = chronological.filter { entry ->
            overallValues.any { it.first.entryKey == entry.entryKey } ||
                agValues.any { it.first.entryKey == entry.entryKey }
        }
        val xCoordsByKey = participatingEntries.zip(computeChronologicalNormalizedX(participatingEntries))
            .associate { (entry, x) -> entry.entryKey to x }

        // Compute outlier-resilient bounds per series so small Age-Group ranks never falsely
        // fence normal Overall ranks into outliers when plotted on a shared axis.
        val overallBounds = overallValues.map { it.second }.sorted().takeIf { it.isNotEmpty() }
            ?.let { computeScalingBounds(it) }
        val agBounds = agValues.map { it.second }.sorted().takeIf { it.isNotEmpty() }
            ?.let { computeScalingBounds(it) }
        val scaleMin = listOfNotNull(overallBounds?.first, agBounds?.first).minOrNull() ?: allValues.first()
        val scaleMax = listOfNotNull(overallBounds?.second, agBounds?.second).maxOrNull() ?: allValues.last()
        val hasFencing = (overallBounds?.third == true) || (agBounds?.third == true)
        val scaleMid = (scaleMin + scaleMax) / 2.0

        fun toNormalizedY(v: Double): Pair<Float, Boolean> {
            val isOutlier = hasFencing && (v < scaleMin || v > scaleMax)
            // Lower Top-% or lower Rank (#1) is better -> plots higher on canvas (closer to 1.0f)
            val normY = if (scaleMax <= scaleMin) {
                0.5f
            } else {
                ((scaleMax - v) / (scaleMax - scaleMin)).toFloat().coerceIn(0f, 1f)
            }
            return normY to isOutlier
        }

        val overallPoints = overallValues.map { (entry, value) ->
            val (ny, outlier) = toNormalizedY(value)
            RacePlacementPoint(
                entry = entry,
                normalizedX = xCoordsByKey[entry.entryKey] ?: 0.5f,
                normalizedY = ny,
                rawValue = value,
                isPodium = entry.isOverallPodium,
                isClampedOutlier = outlier
            )
        }
        val agPoints = agValues.map { (entry, value) ->
            val (ny, outlier) = toNormalizedY(value)
            RacePlacementPoint(
                entry = entry,
                normalizedX = xCoordsByKey[entry.entryKey] ?: 0.5f,
                normalizedY = ny,
                rawValue = value,
                isPodium = entry.isAgeGroupPodium,
                isClampedOutlier = outlier
            )
        }

        val isFlatDomain = abs(scaleMax - scaleMin) < FLAT_DOMAIN_EPSILON
        val (topLabel, midLabel, bottomLabel) = when (mode) {
            RacePlacementMode.PERCENTILE -> if (isFlatDomain) {
                Triple("", formatPercentTick(scaleMid, locale), "")
            } else {
                Triple(
                    formatPercentTick(scaleMin, locale),
                    formatPercentTick(scaleMid, locale),
                    formatPercentTick(scaleMax, locale)
                )
            }
            RacePlacementMode.RANK -> if (isFlatDomain) {
                Triple("", "#${scaleMid.roundToInt().coerceAtLeast(1)}", "")
            } else {
                Triple(
                    "#${scaleMin.roundToInt().coerceAtLeast(1)}",
                    "#${scaleMid.roundToInt().coerceAtLeast(1)}",
                    "#${scaleMax.roundToInt().coerceAtLeast(1)}"
                )
            }
        }

        val minEpoch = participatingEntries.first().epochSec
        val maxEpoch = participatingEntries.last().epochSec
        val xTicks = RaceHistoryChartMath.computeTimeAxisTicks(
            minEpochSec = minEpoch,
            maxEpochSec = maxEpoch,
            pointCount = participatingEntries.size,
            locale = locale
        )

        return RacePlacementSeries(
            mode = mode,
            overallPoints = overallPoints,
            ageGroupPoints = agPoints,
            omittedMissingDenominatorCount = omittedDenominators,
            yAxisTopLabel = topLabel,
            yAxisMidLabel = midLabel,
            yAxisBottomLabel = bottomLabel,
            xAxisStartLabel = participatingEntries.first().axisDateLabel,
            xAxisEndLabel = if (participatingEntries.size > 1) participatingEntries.last().axisDateLabel else "",
            xAxisTicks = xTicks,
            minEpochSec = minEpoch,
            maxEpochSec = maxEpoch
        )
    }

    internal fun computeChronologicalNormalizedX(entries: List<EvaluatedRaceEntry>): List<Float> = when (entries.size) {
        0 -> emptyList()
        1 -> listOf(CENTER_NORMALIZED_Y)
        else -> {
            val minEpoch = entries.first().epochSec
            val maxEpoch = entries.last().epochSec
            val span = maxEpoch - minEpoch
            if (span > 0L) {
                entries.map { ((it.epochSec - minEpoch).toDouble() / span.toDouble()).toFloat().coerceIn(0f, 1f) }
            } else {
                entries.indices.map { it.toFloat() / (entries.size - 1).toFloat() }
            }
        }
    }

    private fun formatPercentTick(pct: Double, locale: Locale): String =
        if (pct < 10.0) {
            String.format(locale, "%.1f%%", pct)
        } else {
            String.format(locale, "%.0f%%", pct)
        }
}

private const val FLAT_DOMAIN_EPSILON = 1e-6
private const val CENTER_NORMALIZED_Y = 0.5f

private data class PerformanceSeriesInput(
    val entries: List<EvaluatedRaceEntry>,
    val bucket: RaceDistanceBucket,
    val sportType: RaceSportType,
    val overallPrEntryKey: String?,
    val isDistanceScoped: Boolean,
    val discipline: TriathlonTrendDiscipline,
    val unit: MyUnits,
    val locale: Locale
)

private fun resolvePlotMode(
    bucket: RaceDistanceBucket,
    sportType: RaceSportType
): RacePerformancePlotMode = when {
    bucket.isStandard || sportType == RaceSportType.TRIATHLON -> RacePerformancePlotMode.OFFICIAL_TIME
    sportType == RaceSportType.RUN -> RacePerformancePlotMode.OFFICIAL_PACE
    else -> RacePerformancePlotMode.OFFICIAL_SPEED
}

private fun extractPerformanceMetric(
    entry: EvaluatedRaceEntry,
    plotMode: RacePerformancePlotMode
): Double? = when (plotMode) {
    RacePerformancePlotMode.OFFICIAL_TIME -> entry.officialTimeMs?.takeIf { it > 0L }?.toDouble()
    RacePerformancePlotMode.OFFICIAL_PACE -> entry.officialPaceMinPerUnit?.takeIf { it > 0.0 }
    RacePerformancePlotMode.OFFICIAL_SPEED -> entry.officialSpeedUserUnit?.takeIf { it > 0.0 }
}

private fun formatPerformanceAxisLabels(
    plotMode: RacePerformancePlotMode,
    scaleMin: Double,
    scaleMid: Double,
    scaleMax: Double,
    unit: MyUnits,
    locale: Locale
): Triple<String, String, String> {
    val isFlatDomain = abs(scaleMax - scaleMin) < FLAT_DOMAIN_EPSILON
    val formatVal: (Double) -> String = when (plotMode) {
        RacePerformancePlotMode.OFFICIAL_TIME -> { v -> RaceHistoryEvaluator.formatOfficialTimeMs(v.roundToLong()) }
        RacePerformancePlotMode.OFFICIAL_PACE ->
            PaceFormatter().let { pf -> { v -> pf.formatPaceMinutes(v, unit) } }
        RacePerformancePlotMode.OFFICIAL_SPEED ->
            SpeedFormatter().let { sf -> { v -> sf.formatUserUnit(v, locale) } }
    }
    return if (isFlatDomain) {
        Triple("", formatVal(scaleMid), "")
    } else if (plotMode == RacePerformancePlotMode.OFFICIAL_SPEED) {
        Triple(formatVal(scaleMax), formatVal(scaleMid), formatVal(scaleMin))
    } else {
        Triple(formatVal(scaleMin), formatVal(scaleMid), formatVal(scaleMax))
    }
}

private fun buildPerformanceSeries(input: PerformanceSeriesInput): RacePerformanceSeries {
    val basePlotMode = resolvePlotMode(input.bucket, input.sportType)
    val isLegMode = input.discipline != TriathlonTrendDiscipline.TOTAL
    val chronologicalPairs = extractPerformancePairs(input, basePlotMode, isLegMode)
    if (chronologicalPairs.isEmpty()) {
        return RacePerformanceSeries(
            plotMode = basePlotMode,
            points = emptyList(),
            prEntryKey = null,
            triathlonDiscipline = input.discipline
        )
    }

    val chronological = chronologicalPairs.map { it.first }
    val rawValues = chronologicalPairs.map { it.second }
    val seriesPrEntryKey = resolvePerformanceSeriesPrKey(input, chronologicalPairs, isLegMode)
    val bounds = RaceHistoryEvaluator.computeScalingBounds(rawValues.sorted())
    val effectivePlotMode = if (isLegMode) RacePerformancePlotMode.OFFICIAL_TIME else basePlotMode
    val points = buildPerformancePoints(
        input = input,
        chronological = chronological,
        rawValues = rawValues,
        bounds = bounds,
        seriesPrEntryKey = seriesPrEntryKey,
        effectivePlotMode = effectivePlotMode
    )
    val (scaleMin, scaleMax, _) = bounds
    val (topLabel, midLabel, bottomLabel) = formatPerformanceAxisLabels(
        effectivePlotMode, scaleMin, (scaleMin + scaleMax) / 2.0, scaleMax, input.unit, input.locale
    )
    val minEpoch = chronological.first().epochSec
    val maxEpoch = chronological.last().epochSec
    return RacePerformanceSeries(
        plotMode = effectivePlotMode,
        points = points,
        prEntryKey = seriesPrEntryKey,
        yAxisTopLabel = topLabel,
        yAxisMidLabel = midLabel,
        yAxisBottomLabel = bottomLabel,
        xAxisStartLabel = chronological.first().axisDateLabel,
        xAxisEndLabel = if (chronological.size > 1) chronological.last().axisDateLabel else "",
        triathlonDiscipline = input.discipline,
        xAxisTicks = RaceHistoryChartMath.computeTimeAxisTicks(
            minEpochSec = minEpoch,
            maxEpochSec = maxEpoch,
            pointCount = chronological.size,
            locale = input.locale
        ),
        minEpochSec = minEpoch,
        maxEpochSec = maxEpoch
    )
}

private fun extractPerformancePairs(
    input: PerformanceSeriesInput,
    basePlotMode: RacePerformancePlotMode,
    isLegMode: Boolean
): List<Pair<EvaluatedRaceEntry, Double>> = input.entries
    .sortedWith(compareBy<EvaluatedRaceEntry> { it.epochSec }.thenBy { it.entryKey })
    .mapNotNull { entry ->
        val raw = if (isLegMode) {
            RaceHistoryChartMath.extractTriathlonDisciplineTimeMs(entry, input.discipline)?.toDouble()
        } else {
            extractPerformanceMetric(entry, basePlotMode)
        }
        raw?.let { entry to it }
    }

private fun resolvePerformanceSeriesPrKey(
    input: PerformanceSeriesInput,
    pairs: List<Pair<EvaluatedRaceEntry, Double>>,
    isLegMode: Boolean
): String? = when {
    !isLegMode -> input.overallPrEntryKey
    input.bucket.isStandard || input.isDistanceScoped -> pairs
        .minWithOrNull(
            compareBy<Pair<EvaluatedRaceEntry, Double>> { it.second }.thenBy { it.first.epochSec }
        )
        ?.first?.entryKey
    else -> null
}

private fun buildPerformancePoints(
    input: PerformanceSeriesInput,
    chronological: List<EvaluatedRaceEntry>,
    rawValues: List<Double>,
    bounds: Triple<Double, Double, Boolean>,
    seriesPrEntryKey: String?,
    effectivePlotMode: RacePerformancePlotMode
): List<RacePerformancePoint> {
    val isLegMode = input.discipline != TriathlonTrendDiscipline.TOTAL
    val (scaleMin, scaleMax, hasFencing) = bounds
    val xCoords = RaceHistoryEvaluator.computeChronologicalNormalizedX(chronological)
    return chronological.mapIndexed { index, entry ->
        val value = rawValues[index]
        val normY = normalizePerformanceY(value, scaleMin, scaleMax, effectivePlotMode)
        val metricTimeMs = if (isLegMode) value.roundToLong() else entry.officialTimeMs
        val formattedMetricTime = if (isLegMode) {
            RaceHistoryEvaluator.formatOfficialTimeMs(value.roundToLong())
        } else {
            entry.formattedTime
        }
        val legPaceOrSpeed = if (isLegMode) {
            RaceHistoryChartMath.formatTriathlonLegPaceOrSpeed(entry, input.discipline, input.unit, input.locale)
        } else {
            ""
        }
        RacePerformancePoint(
            entry = entry,
            normalizedX = xCoords[index],
            normalizedY = normY,
            isPr = entry.entryKey == seriesPrEntryKey,
            isClampedOutlier = hasFencing && (value < scaleMin || value > scaleMax),
            metricTimeMs = metricTimeMs,
            formattedMetricTime = formattedMetricTime,
            formattedLegPaceOrSpeed = legPaceOrSpeed
        )
    }
}

private fun normalizePerformanceY(
    value: Double,
    scaleMin: Double,
    scaleMax: Double,
    plotMode: RacePerformancePlotMode
): Float = when {
    scaleMax <= scaleMin -> CENTER_NORMALIZED_Y
    plotMode == RacePerformancePlotMode.OFFICIAL_SPEED ->
        ((value - scaleMin) / (scaleMax - scaleMin)).toFloat().coerceIn(0f, 1f)
    else ->
        ((scaleMax - value) / (scaleMax - scaleMin)).toFloat().coerceIn(0f, 1f)
}

private const val INFER_TOLERANCE_5K_M: Double = 75.0
private const val INFER_TOLERANCE_10K_M: Double = 150.0
private const val INFER_TOLERANCE_HM_M: Double = 250.0
private const val INFER_TOLERANCE_MARATHON_M: Double = 350.0
private const val INFER_TOLERANCE_40K_M: Double = 400.0
private const val INFER_TOLERANCE_100K_M: Double = 500.0
private const val INFER_TOLERANCE_150K_M: Double = 750.0
private const val INFER_TOLERANCE_200K_M: Double = 1_000.0
private const val INFER_TOLERANCE_TRI_SPRINT_M: Double = 750.0
private const val INFER_TOLERANCE_TRI_OLYMPIC_M: Double = 1_000.0
private const val INFER_TOLERANCE_TRI_MIDDLE_M: Double = 2_000.0
private const val INFER_TOLERANCE_TRI_FULL_M: Double = 3_000.0

private fun inferRaceDistanceBucket(
    meters: Double?,
    sportType: RaceSportType = RaceSportType.RUN
): RaceDistanceBucket {
    val validMeters = meters?.takeIf { it.isFinite() && it > 0.0 }
    return if (validMeters == null) {
        RaceDistanceBucket.CAT_CUSTOM
    } else {
        when (sportType) {
            RaceSportType.BIKE -> inferBikeDistanceBucket(validMeters)
            RaceSportType.RUN -> inferRunDistanceBucket(validMeters)
            RaceSportType.TRIATHLON -> inferTriathlonDistanceBucket(validMeters)
            RaceSportType.OTHER -> inferGenericDistanceBucket(validMeters)
        }
    }
}

private fun inferTriathlonDistanceBucket(meters: Double): RaceDistanceBucket = when {
    abs(meters - RaceDistanceCategory.DIST_TRI_SPRINT_TOTAL_M) <= INFER_TOLERANCE_TRI_SPRINT_M ->
        RaceDistanceBucket.CAT_TRI_SPRINT
    abs(meters - RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M) <= INFER_TOLERANCE_TRI_OLYMPIC_M ->
        RaceDistanceBucket.CAT_TRI_OLYMPIC
    abs(meters - RaceDistanceCategory.DIST_TRI_MIDDLE_TOTAL_M) <= INFER_TOLERANCE_TRI_MIDDLE_M ->
        RaceDistanceBucket.CAT_TRI_MIDDLE_70_3
    abs(meters - RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M) <= INFER_TOLERANCE_TRI_FULL_M ->
        RaceDistanceBucket.CAT_TRI_FULL
    else -> RaceDistanceBucket.CAT_CUSTOM
}

private fun inferBikeDistanceBucket(meters: Double): RaceDistanceBucket = when {
    abs(meters - RaceDistanceCategory.DIST_40K_M) <= INFER_TOLERANCE_40K_M -> RaceDistanceBucket.CAT_40K_TT
    abs(meters - RaceDistanceCategory.DIST_100K_M) <= INFER_TOLERANCE_100K_M -> RaceDistanceBucket.CAT_100K
    abs(meters - RaceDistanceCategory.DIST_150K_M) <= INFER_TOLERANCE_150K_M -> RaceDistanceBucket.CAT_150K
    abs(meters - RaceDistanceCategory.DIST_200K_M) <= INFER_TOLERANCE_200K_M -> RaceDistanceBucket.CAT_200K
    else -> RaceDistanceBucket.CAT_CUSTOM
}

private fun inferRunDistanceBucket(meters: Double): RaceDistanceBucket = when {
    abs(meters - RaceDistanceCategory.DIST_5K_M) <= INFER_TOLERANCE_5K_M -> RaceDistanceBucket.CAT_5K
    abs(meters - RaceDistanceCategory.DIST_10K_M) <= INFER_TOLERANCE_10K_M -> RaceDistanceBucket.CAT_10K
    abs(meters - RaceDistanceCategory.DIST_HALF_MARATHON_M) <= INFER_TOLERANCE_HM_M ->
        RaceDistanceBucket.CAT_HALF_MARATHON
    abs(meters - RaceDistanceCategory.DIST_MARATHON_M) <= INFER_TOLERANCE_MARATHON_M ->
        RaceDistanceBucket.CAT_MARATHON
    else -> RaceDistanceBucket.CAT_CUSTOM
}

private fun inferGenericDistanceBucket(meters: Double): RaceDistanceBucket = when {
    abs(meters - RaceDistanceCategory.DIST_5K_M) <= INFER_TOLERANCE_5K_M -> RaceDistanceBucket.CAT_5K
    abs(meters - RaceDistanceCategory.DIST_10K_M) <= INFER_TOLERANCE_10K_M -> RaceDistanceBucket.CAT_10K
    else -> RaceDistanceBucket.CAT_CUSTOM
}
