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
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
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
    val sportType: BSportType,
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
    val isPr: Boolean = false
)

/**
 * Personal Best record for a standard official distance category (`REQ-REV-020.1`).
 */
@Immutable
data class StandardDistancePr(
    val bucket: RaceDistanceBucket,
    val sportType: BSportType,
    val formattedTime: String,
    val formattedPaceOrSpeed: String,
    val eventName: String,
    val displayDate: String,
    val workoutId: Long?
)

/**
 * Career-level Race Summary totals across active race results (`REQ-REV-020.1`).
 */
@Immutable
data class RaceCareerSummary(
    val totalRaces: Int = 0,
    val overallPodiums: Int = 0,
    val ageGroupPodiums: Int = 0,
    val standardPrs: List<StandardDistancePr> = emptyList()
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
    val isClampedOutlier: Boolean = false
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
    val xAxisEndLabel: String = ""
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
    val xAxisEndLabel: String = ""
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
    val availableSports: List<BSportType>,
    val selectedSport: BSportType,
    val availableBuckets: List<RaceDistanceBucket>,
    val selectedBucket: RaceDistanceBucket,
    val customDistanceOptions: List<CustomDistanceOption>,
    val selectedCustomDistanceKey: String?,
    val careerSummary: RaceCareerSummary,
    val filteredEntries: List<EvaluatedRaceEntry>,
    val performanceSeries: RacePerformanceSeries,
    val placementSeries: RacePlacementSeries
)

/**
 * Pure-JVM Race History Evaluation & multi-season trend math engine (`REQ-REV-020`, `ATT-9027`).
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

    /** Canonical sport chip order: specific sports first, `Other` (`UNKNOWN`) strictly far right (`Design Guidelines §1.2`). */
    val CANONICAL_SPORT_ORDER: List<BSportType> = listOf(
        BSportType.RUN,
        BSportType.BIKE,
        BSportType.UNKNOWN
    )

    private val ISO_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val DISPLAY_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.US)

    /**
     * Evaluates all race results against active [workouts], applying sport/distance/custom filters
     * and computing career summary, performance progression, and placement progression series.
     */
    fun evaluate(
        raceResults: List<RaceResult>,
        workouts: List<WorkoutData>,
        selectedSport: BSportType? = null,
        selectedBucket: RaceDistanceBucket? = null,
        selectedCustomDistanceKey: String? = null,
        placementMode: RacePlacementMode = RacePlacementMode.PERCENTILE,
        unit: MyUnits = MyUnits.METRIC,
        locale: Locale = Locale.US
    ): RaceHistoryEvaluation {
        val activeEntries = resolveActiveRaceEntries(raceResults, workouts, unit, locale)
        val availableSports = CANONICAL_SPORT_ORDER.filter { sport ->
            activeEntries.any { it.sportType == sport }
        }
        val resolvedSport = when {
            selectedSport != null && selectedSport in availableSports -> selectedSport
            availableSports.isNotEmpty() -> availableSports.first()
            else -> selectedSport ?: BSportType.RUN
        }

        val sportEntries = activeEntries.filter { it.sportType == resolvedSport }
        val availableBuckets = RaceDistanceBucket.entries.filter { bucket ->
            sportEntries.any { it.distanceBucket == bucket }
        }
        val resolvedBucket = when {
            selectedBucket != null && selectedBucket in availableBuckets -> selectedBucket
            availableBuckets.isNotEmpty() -> availableBuckets.first()
            selectedBucket != null -> selectedBucket
            resolvedSport == BSportType.BIKE -> RaceDistanceBucket.CAT_100K
            resolvedSport == BSportType.RUN -> RaceDistanceBucket.CAT_10K
            else -> RaceDistanceBucket.CAT_CUSTOM
        }

        val bucketEntries = sportEntries.filter { it.distanceBucket == resolvedBucket }

        val customOptions = if (resolvedBucket == RaceDistanceBucket.CAT_CUSTOM) {
            buildCustomDistanceOptions(bucketEntries)
        } else {
            emptyList()
        }
        val resolvedCustomKey = if (
            resolvedBucket == RaceDistanceBucket.CAT_CUSTOM &&
            selectedCustomDistanceKey != null &&
            customOptions.any { it.key == selectedCustomDistanceKey }
        ) {
            selectedCustomDistanceKey
        } else {
            null
        }

        val scopedEntries = if (resolvedCustomKey != null) {
            bucketEntries.filter { it.customDistanceKey == resolvedCustomKey }
        } else {
            bucketEntries
        }

        val prEntryKey = findPersonalBestEntryKey(scopedEntries, resolvedBucket)
        val markedEntries = scopedEntries.map { entry ->
            entry.copy(isPr = entry.entryKey == prEntryKey)
        }

        val careerSummary = buildCareerSummary(activeEntries, resolvedSport)
        val performanceSeries = buildPerformanceSeries(
            entries = markedEntries,
            bucket = resolvedBucket,
            sportType = resolvedSport,
            prEntryKey = prEntryKey,
            unit = unit,
            locale = locale
        )
        val placementSeries = buildPlacementSeries(
            entries = markedEntries,
            mode = placementMode,
            locale = locale
        )

        return RaceHistoryEvaluation(
            allActiveEntries = activeEntries,
            availableSports = availableSports,
            selectedSport = resolvedSport,
            availableBuckets = availableBuckets,
            selectedBucket = resolvedBucket,
            customDistanceOptions = customOptions,
            selectedCustomDistanceKey = resolvedCustomKey,
            careerSummary = careerSummary,
            filteredEntries = markedEntries.sortedWith(
                compareByDescending<EvaluatedRaceEntry> { it.epochSec }.thenByDescending { it.entryKey }
            ),
            performanceSeries = performanceSeries,
            placementSeries = placementSeries
        )
    }

    /**
     * Resolves active race results (excluding results whose linked workout has `race == false`)
     * into chronologically sorted [EvaluatedRaceEntry] records.
     */
    fun resolveActiveRaceEntries(
        raceResults: List<RaceResult>,
        workouts: List<WorkoutData>,
        unit: MyUnits = MyUnits.METRIC,
        locale: Locale = Locale.US
    ): List<EvaluatedRaceEntry> {
        val workoutsById = workouts.associateBy { it.id }
        val paceFormatter = PaceFormatter()
        val speedFormatter = SpeedFormatter()

        return raceResults.mapIndexedNotNull { index, result ->
            val linkedWorkout = result.workoutId?.let { workoutsById[it] }
            // Exclude linked results whose workout is no longer flagged as a Race
            if (linkedWorkout != null && !linkedWorkout.race) {
                return@mapIndexedNotNull null
            }

            val sportType = parseSportType(result.bSport, linkedWorkout?.bSportType)
            val bucket = resolveDistanceBucket(result.distanceCategory, result.officialDistanceM, sportType)
            val distanceM = resolveOfficialDistanceMeters(result.officialDistanceM, bucket)
            val timeMs = result.officialTimeMs?.takeIf { it > 0L }

            val isPace = sportType == BSportType.RUN
            val unitMeters = if (unit == MyUnits.IMPERIAL) BANALService.METER_PER_MILE else METERS_PER_KM

            val speedMps: Double? = if (distanceM != null && timeMs != null) {
                val sec = timeMs / MS_PER_SECOND
                if (sec > 0.0) distanceM / sec else null
            } else {
                null
            }

            val paceMinPerUnit: Double? = if (distanceM != null && timeMs != null && distanceM > 0.0) {
                (timeMs / MS_PER_MINUTE) / (distanceM / unitMeters)
            } else {
                null
            }

            val speedUserUnit: Double? = if (distanceM != null && timeMs != null && timeMs > 0L) {
                (distanceM / unitMeters) / (timeMs / MS_PER_HOUR)
            } else {
                null
            }

            val formattedPaceOrSpeed = when {
                isPace && paceMinPerUnit != null ->
                    paceFormatter.formatPaceMinutesWithUnits(paceMinPerUnit, unit)
                !isPace && speedUserUnit != null ->
                    speedFormatter.formatUserUnitWithUnits(speedUserUnit, unit, locale)
                else -> "--"
            }

            val (epochSec, displayDate, axisDateLabel) = resolveDateInfo(
                rawRaceDate = result.raceDate,
                linkedWorkout = linkedWorkout,
                locale = locale
            )

            val eventName = result.eventName?.trim().takeUnless { it.isNullOrEmpty() }
                ?: linkedWorkout?.workoutName?.trim().takeUnless { it.isNullOrEmpty() }
                ?: displayDate

            val overallPlace = result.placeOverall?.takeIf { it > 0 }
            val totalFinishers = result.totalFinishers?.takeIf { it > 0 }
            val overallPct = calculatePercentile(overallPlace, totalFinishers)

            val agPlace = result.placeAgeGroup?.takeIf { it > 0 }
            val totalAgFinishers = result.totalAgeGroupFinishers?.takeIf { it > 0 }
            val agPct = calculatePercentile(agPlace, totalAgFinishers)

            val formattedDistance = distanceM?.let { formatOfficialDistance(it, unit, locale) } ?: "--"
            val customKey = if (bucket == RaceDistanceBucket.CAT_CUSTOM && distanceM != null) {
                buildCustomDistanceKey(distanceM, unit, locale)
            } else {
                null
            }

            val entryKey = when {
                result.id > 0L -> "rr_${result.id}"
                result.workoutId != null -> "w_${result.workoutId}"
                else -> "idx_$index"
            }

            EvaluatedRaceEntry(
                entryKey = entryKey,
                raceResultId = result.id,
                workoutId = result.workoutId,
                sportType = sportType,
                eventName = eventName,
                epochSec = epochSec,
                displayDate = displayDate,
                axisDateLabel = axisDateLabel,
                distanceBucket = bucket,
                officialDistanceM = distanceM,
                formattedDistance = formattedDistance,
                customDistanceKey = customKey,
                officialTimeMs = timeMs,
                formattedTime = timeMs?.let { formatOfficialTimeMs(it) } ?: "--",
                officialSpeedMps = speedMps,
                officialPaceMinPerUnit = paceMinPerUnit,
                officialSpeedUserUnit = speedUserUnit,
                formattedPaceOrSpeed = formattedPaceOrSpeed,
                isPaceMetric = isPace,
                placeOverall = overallPlace,
                totalFinishers = totalFinishers,
                overallPercentilePct = overallPct,
                ageGroup = result.ageGroup?.trim().takeUnless { it.isNullOrEmpty() },
                placeAgeGroup = agPlace,
                totalAgeGroupFinishers = totalAgFinishers,
                ageGroupPercentilePct = agPct,
                isOverallPodium = overallPlace != null && overallPlace in 1..PODIUM_MAX_RANK,
                isAgeGroupPodium = agPlace != null && agPlace in 1..PODIUM_MAX_RANK
            )
        }.sortedWith(compareBy<EvaluatedRaceEntry> { it.epochSec }.thenBy { it.entryKey })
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
     * Formats an official distance in meters cleanly for the user's [unit] preference.
     */
    fun formatOfficialDistance(meters: Double, unit: MyUnits, locale: Locale = Locale.US): String {
        if (!meters.isFinite() || meters <= 0.0) return "--"
        return when (unit) {
            MyUnits.METRIC -> {
                if (meters < METERS_PER_KM) {
                    String.format(locale, "%d m", meters.roundToInt().coerceAtLeast(1))
                } else {
                    val km = meters / METERS_PER_KM
                    when {
                        abs(km - km.roundToInt()) < 0.01 -> String.format(locale, "%d km", km.roundToInt())
                        abs(km * 10.0 - (km * 10.0).roundToInt()) < 0.05 -> String.format(locale, "%.1f km", km)
                        else -> String.format(locale, "%.2f km", km)
                    }
                }
            }
            MyUnits.IMPERIAL -> {
                val miles = meters / BANALService.METER_PER_MILE
                when {
                    miles < 0.5 -> String.format(locale, "%.2f mi", miles)
                    abs(miles - miles.roundToInt()) < 0.01 -> String.format(locale, "%d mi", miles.roundToInt())
                    else -> String.format(locale, "%.1f mi", miles)
                }
            }
        }
    }

    /**
     * Maps stored `RaceResults.distance_category` (or sport-aware inferred official meters) to
     * [RaceDistanceBucket]. Preserves all legacy stored category keys across sports (`ATT-10031`).
     */
    fun resolveDistanceBucket(
        rawCategory: String?,
        officialDistanceM: Double?,
        sportType: BSportType = BSportType.RUN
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
            RaceDistanceCategory.CAT_CUSTOM -> RaceDistanceBucket.CAT_CUSTOM
            else -> inferRaceDistanceBucket(officialDistanceM, sportType)
        }
    }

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

    private fun parseSportType(rawSport: String?, fallback: BSportType?): BSportType {
        val normalized = rawSport?.trim()?.uppercase(Locale.US)
        return when (normalized) {
            "RUN", "RUNNING" -> BSportType.RUN
            "BIKE", "CYCLING", "RIDE" -> BSportType.BIKE
            "UNKNOWN", "OTHER" -> BSportType.UNKNOWN
            else -> fallback ?: BSportType.UNKNOWN
        }
    }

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
        bucket: RaceDistanceBucket
    ): String? {
        if (entries.isEmpty()) return null
        return if (bucket.isStandard) {
            entries
                .filter { it.officialTimeMs != null && it.officialTimeMs > 0L }
                .minWithOrNull(compareBy<EvaluatedRaceEntry> { it.officialTimeMs!! }.thenBy { it.epochSec })
                ?.entryKey
        } else {
            entries
                .filter { it.officialSpeedMps != null && it.officialSpeedMps > 0.0 }
                .minWithOrNull(compareByDescending<EvaluatedRaceEntry> { it.officialSpeedMps!! }.thenBy { it.epochSec })
                ?.entryKey
        }
    }

    private fun buildCareerSummary(
        allActiveEntries: List<EvaluatedRaceEntry>,
        selectedSport: BSportType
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
        return RaceCareerSummary(
            totalRaces = allActiveEntries.size,
            overallPodiums = allActiveEntries.count { it.isOverallPodium },
            ageGroupPodiums = allActiveEntries.count { it.isAgeGroupPodium },
            standardPrs = prs
        )
    }

    private fun buildPerformanceSeries(
        entries: List<EvaluatedRaceEntry>,
        bucket: RaceDistanceBucket,
        sportType: BSportType,
        prEntryKey: String?,
        unit: MyUnits,
        locale: Locale
    ): RacePerformanceSeries {
        val plotMode = when {
            bucket.isStandard -> RacePerformancePlotMode.OFFICIAL_TIME
            sportType == BSportType.RUN -> RacePerformancePlotMode.OFFICIAL_PACE
            else -> RacePerformancePlotMode.OFFICIAL_SPEED
        }

        val chronological = entries
            .sortedWith(compareBy<EvaluatedRaceEntry> { it.epochSec }.thenBy { it.entryKey })
            .filter { entry ->
                when (plotMode) {
                    RacePerformancePlotMode.OFFICIAL_TIME -> entry.officialTimeMs != null && entry.officialTimeMs > 0L
                    RacePerformancePlotMode.OFFICIAL_PACE -> entry.officialPaceMinPerUnit != null && entry.officialPaceMinPerUnit > 0.0
                    RacePerformancePlotMode.OFFICIAL_SPEED -> entry.officialSpeedUserUnit != null && entry.officialSpeedUserUnit > 0.0
                }
            }

        if (chronological.isEmpty()) {
            return RacePerformanceSeries(plotMode = plotMode, points = emptyList(), prEntryKey = null)
        }

        val paceFormatter = PaceFormatter()
        val speedFormatter = SpeedFormatter()

        val rawValues = chronological.map { entry ->
            when (plotMode) {
                RacePerformancePlotMode.OFFICIAL_TIME -> entry.officialTimeMs!!.toDouble()
                RacePerformancePlotMode.OFFICIAL_PACE -> entry.officialPaceMinPerUnit!!
                RacePerformancePlotMode.OFFICIAL_SPEED -> entry.officialSpeedUserUnit!!
            }
        }
        val (scaleMin, scaleMax, hasFencing) = computeScalingBounds(rawValues.sorted())
        val scaleMid = (scaleMin + scaleMax) / 2.0
        val xCoords = computeChronologicalNormalizedX(chronological)

        val points = chronological.mapIndexed { index, entry ->
            val value = rawValues[index]
            val isOutlier = hasFencing && (value < scaleMin || value > scaleMax)
            val normY = when {
                scaleMax <= scaleMin -> 0.5f
                plotMode == RacePerformancePlotMode.OFFICIAL_SPEED ->
                    ((value - scaleMin) / (scaleMax - scaleMin)).toFloat().coerceIn(0f, 1f)
                else ->
                    // Athletic "faster-is-higher": lower official time / lower min-per-unit pace plots higher
                    ((scaleMax - value) / (scaleMax - scaleMin)).toFloat().coerceIn(0f, 1f)
            }
            RacePerformancePoint(
                entry = entry,
                normalizedX = xCoords[index],
                normalizedY = normY,
                isPr = entry.entryKey == prEntryKey,
                isClampedOutlier = isOutlier
            )
        }

        val isFlatDomain = abs(scaleMax - scaleMin) < 1e-6
        val (topLabel, midLabel, bottomLabel) = when (plotMode) {
            RacePerformancePlotMode.OFFICIAL_TIME -> if (isFlatDomain) {
                Triple("", formatOfficialTimeMs(scaleMid.roundToLong()), "")
            } else {
                Triple(
                    formatOfficialTimeMs(scaleMin.roundToLong()),
                    formatOfficialTimeMs(scaleMid.roundToLong()),
                    formatOfficialTimeMs(scaleMax.roundToLong())
                )
            }
            RacePerformancePlotMode.OFFICIAL_PACE -> if (isFlatDomain) {
                Triple("", paceFormatter.formatPaceMinutes(scaleMid, unit), "")
            } else {
                Triple(
                    paceFormatter.formatPaceMinutes(scaleMin, unit),
                    paceFormatter.formatPaceMinutes(scaleMid, unit),
                    paceFormatter.formatPaceMinutes(scaleMax, unit)
                )
            }
            RacePerformancePlotMode.OFFICIAL_SPEED -> if (isFlatDomain) {
                Triple("", speedFormatter.formatUserUnit(scaleMid, locale), "")
            } else {
                Triple(
                    speedFormatter.formatUserUnit(scaleMax, locale),
                    speedFormatter.formatUserUnit(scaleMid, locale),
                    speedFormatter.formatUserUnit(scaleMin, locale)
                )
            }
        }

        return RacePerformanceSeries(
            plotMode = plotMode,
            points = points,
            prEntryKey = prEntryKey,
            yAxisTopLabel = topLabel,
            yAxisMidLabel = midLabel,
            yAxisBottomLabel = bottomLabel,
            xAxisStartLabel = chronological.first().axisDateLabel,
            xAxisEndLabel = if (chronological.size > 1) chronological.last().axisDateLabel else ""
        )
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

        val isFlatDomain = abs(scaleMax - scaleMin) < 1e-6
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

        return RacePlacementSeries(
            mode = mode,
            overallPoints = overallPoints,
            ageGroupPoints = agPoints,
            omittedMissingDenominatorCount = omittedDenominators,
            yAxisTopLabel = topLabel,
            yAxisMidLabel = midLabel,
            yAxisBottomLabel = bottomLabel,
            xAxisStartLabel = participatingEntries.first().axisDateLabel,
            xAxisEndLabel = if (participatingEntries.size > 1) participatingEntries.last().axisDateLabel else ""
        )
    }

    private fun computeChronologicalNormalizedX(entries: List<EvaluatedRaceEntry>): List<Float> {
        val n = entries.size
        if (n == 0) return emptyList()
        if (n == 1) return listOf(0.5f)
        val minEpoch = entries.first().epochSec
        val maxEpoch = entries.last().epochSec
        val span = maxEpoch - minEpoch
        return if (span > 0L) {
            entries.map { ((it.epochSec - minEpoch).toDouble() / span.toDouble()).toFloat().coerceIn(0f, 1f) }
        } else {
            entries.indices.map { it.toFloat() / (n - 1).toFloat() }
        }
    }

    private fun formatPercentTick(pct: Double, locale: Locale): String =
        if (pct < 10.0) {
            String.format(locale, "%.1f%%", pct)
        } else {
            String.format(locale, "%.0f%%", pct)
        }
}

private const val INFER_TOLERANCE_5K_M: Double = 75.0
private const val INFER_TOLERANCE_10K_M: Double = 150.0
private const val INFER_TOLERANCE_HM_M: Double = 250.0
private const val INFER_TOLERANCE_MARATHON_M: Double = 350.0
private const val INFER_TOLERANCE_40K_M: Double = 400.0
private const val INFER_TOLERANCE_100K_M: Double = 500.0
private const val INFER_TOLERANCE_150K_M: Double = 750.0
private const val INFER_TOLERANCE_200K_M: Double = 1_000.0

private fun inferRaceDistanceBucket(
    meters: Double?,
    sportType: BSportType = BSportType.RUN
): RaceDistanceBucket {
    val validMeters = meters?.takeIf { it.isFinite() && it > 0.0 }
    return if (validMeters == null) {
        RaceDistanceBucket.CAT_CUSTOM
    } else {
        when (sportType) {
            BSportType.BIKE -> inferBikeDistanceBucket(validMeters)
            BSportType.RUN -> inferRunDistanceBucket(validMeters)
            BSportType.UNKNOWN, BSportType.CONFLICT -> inferGenericDistanceBucket(validMeters)
        }
    }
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
