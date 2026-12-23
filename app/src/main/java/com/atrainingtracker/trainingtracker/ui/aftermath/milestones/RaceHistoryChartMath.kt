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
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Positioned X-axis tick along `[0f, 1f]` plot domain (`REQ-REV-020.2.2`, `ATT-10738`).
 */
@Immutable
data class ChartAxisTick(
    val normalizedX: Float,
    val label: String
)

/**
 * Discipline progression modes available on Triathlon trend charts (`REQ-REV-027.3.2`, `ATT-10738`).
 */
enum class TriathlonTrendDiscipline(val key: String) {
    TOTAL("total"),
    SWIM("swim"),
    BIKE("bike"),
    RUN("run");

    /** Returns the `TriathlonSplitsDisplayStrip` leg key (`swim`/`bike`/`run`) or `null` for [TOTAL]. */
    fun legKeyOrNull(): String? = when (this) {
        TOTAL -> null
        SWIM -> "swim"
        BIKE -> "bike"
        RUN -> "run"
    }
}

/**
 * Pure-JVM helpers for adaptive multi-year X-axis ticks and Triathlon split trend math
 * (`REQ-REV-020.2.2`, `REQ-REV-027.3.2`, `ATT-10738`).
 */
object RaceHistoryChartMath {

    private const val MIN_ADAPTIVE_TICKS = 3
    private const val MAX_ADAPTIVE_TICKS = 5
    private const val SINGLE_POINT_CENTER_X = 0.5f
    private const val MULTI_YEAR_MIN_DAYS = 540L
    private const val SHORT_SPAN_MAX_DAYS = 60L
    private const val MIN_SPLIT_RACES_FOR_SELECTOR = 2
    private const val METERS_PER_100M = 100.0
    private const val METERS_PER_100YD = 91.44
    private const val METERS_PER_KM = 1_000.0
    private const val MS_PER_MINUTE = 60_000.0
    private const val MS_PER_HOUR = 3_600_000.0

    /**
     * Computes `3–5` evenly spaced, distinct X-axis ticks (`YYYY` for multi-year spans,
     * `MMM yy` for multi-month single-season spans, `d MMM` for `< 60`-day spans) along `[0f, 1f]`.
     */
    fun computeTimeAxisTicks(
        minEpochSec: Long,
        maxEpochSec: Long,
        pointCount: Int,
        locale: Locale,
        desiredTickCount: Int = MAX_ADAPTIVE_TICKS
    ): List<ChartAxisTick> {
        val monthYearFmt = DateTimeFormatter.ofPattern("MMM yy", locale)
        return when {
            pointCount <= 0 || minEpochSec <= 0L -> emptyList()
            pointCount == 1 || maxEpochSec <= minEpochSec -> {
                val singleLabel = Instant.ofEpochSecond(minEpochSec)
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()
                    .format(monthYearFmt)
                val xPos = if (pointCount == 1) SINGLE_POINT_CENTER_X else 0f
                listOf(ChartAxisTick(normalizedX = xPos, label = singleLabel))
            }
            else -> computeMultiPointTimeAxisTicks(
                minEpochSec = minEpochSec,
                maxEpochSec = maxEpochSec,
                locale = locale,
                monthYearFmt = monthYearFmt,
                desiredTickCount = desiredTickCount
            )
        }
    }

    private fun computeMultiPointTimeAxisTicks(
        minEpochSec: Long,
        maxEpochSec: Long,
        locale: Locale,
        monthYearFmt: DateTimeFormatter,
        desiredTickCount: Int
    ): List<ChartAxisTick> {
        val startDate = Instant.ofEpochSecond(minEpochSec).atZone(ZoneOffset.UTC).toLocalDate()
        val endDate = Instant.ofEpochSecond(maxEpochSec).atZone(ZoneOffset.UTC).toLocalDate()
        val spanDays = ChronoUnit.DAYS.between(startDate, endDate)
        val yearSpan = endDate.year - startDate.year
        val target = desiredTickCount.coerceIn(MIN_ADAPTIVE_TICKS, MAX_ADAPTIVE_TICKS)

        val multiYearTicks = if (yearSpan >= 2 && spanDays >= MULTI_YEAR_MIN_DAYS) {
            computeEvenYearTicks(minEpochSec, maxEpochSec, yearSpan, target)
        } else {
            null
        }
        val formatter = if (spanDays >= SHORT_SPAN_MAX_DAYS) {
            monthYearFmt
        } else {
            DateTimeFormatter.ofPattern("d MMM", locale)
        }
        return multiYearTicks
            ?: findDistinctEvenTicks(minEpochSec, maxEpochSec, target, MIN_ADAPTIVE_TICKS) { epoch ->
                Instant.ofEpochSecond(epoch).atZone(ZoneOffset.UTC).toLocalDate().format(formatter)
            }
            ?: buildFallbackEndpointTicks(startDate.format(formatter), endDate.format(formatter))
    }

    private fun buildFallbackEndpointTicks(startLabel: String, endLabel: String): List<ChartAxisTick> =
        if (startLabel == endLabel) {
            listOf(ChartAxisTick(SINGLE_POINT_CENTER_X, startLabel))
        } else {
            listOf(ChartAxisTick(0f, startLabel), ChartAxisTick(1f, endLabel))
        }

    /**
     * Computes how many ticks (`3–5`) fit comfortably within [plotWidthPx] given a representative
     * measured [sampleLabelWidthPx] and minimum inter-label spacing [minGapPx].
     */
    fun computeAdaptiveMaxTicks(
        plotWidthPx: Float,
        sampleLabelWidthPx: Float,
        minGapPx: Float
    ): Int {
        if (plotWidthPx <= 0f || sampleLabelWidthPx <= 0f) return MIN_ADAPTIVE_TICKS
        val stride = (sampleLabelWidthPx + minGapPx).coerceAtLeast(1f)
        val fit = ((plotWidthPx + minGapPx) / stride).toInt()
        return fit.coerceIn(MIN_ADAPTIVE_TICKS, MAX_ADAPTIVE_TICKS)
    }

    /** Returns `true` when [splits] carries at least one positive Swim, Bike, or Run split time. */
    fun hasMainLegSplitTime(splits: TriathlonSplits?): Boolean =
        splits != null && (
            (splits.swimTimeMs ?: 0L) > 0L ||
                (splits.bikeTimeMs ?: 0L) > 0L ||
                (splits.runTimeMs ?: 0L) > 0L
            )

    /**
     * Returns `true` when Triathlon discipline selector (`Total | Swim | Bike | Run`) should be
     * exposed (`sportType == TRIATHLON` and `>= 2` races in the active bucket have split times).
     */
    fun supportsTriathlonSplitTrends(
        sportType: RaceSportType,
        entries: List<EvaluatedRaceEntry>
    ): Boolean = sportType == RaceSportType.TRIATHLON &&
        entries.count { hasMainLegSplitTime(it.triathlonSplits) } >= MIN_SPLIT_RACES_FOR_SELECTOR

    /** Extracts the positive duration in milliseconds for [discipline], or `null` if unavailable. */
    fun extractTriathlonDisciplineTimeMs(
        entry: EvaluatedRaceEntry,
        discipline: TriathlonTrendDiscipline
    ): Long? = when (discipline) {
        TriathlonTrendDiscipline.TOTAL -> entry.officialTimeMs?.takeIf { it > 0L }
        TriathlonTrendDiscipline.SWIM -> entry.triathlonSplits?.swimTimeMs?.takeIf { it > 0L }
        TriathlonTrendDiscipline.BIKE -> entry.triathlonSplits?.bikeTimeMs?.takeIf { it > 0L }
        TriathlonTrendDiscipline.RUN -> entry.triathlonSplits?.runTimeMs?.takeIf { it > 0L }
    }

    /**
     * Resolves leg distance in meters for [discipline], preferring explicit recorded split
     * distance and falling back to standard Triathlon preset leg distances (returning `null` for
     * `CAT_CUSTOM` without explicit leg distance or [TriathlonTrendDiscipline.TOTAL]).
     */
    fun resolveTriathlonLegDistanceMeters(
        entry: EvaluatedRaceEntry,
        discipline: TriathlonTrendDiscipline
    ): Double? {
        val splits = entry.triathlonSplits
        val explicit = when (discipline) {
            TriathlonTrendDiscipline.TOTAL -> null
            TriathlonTrendDiscipline.SWIM -> splits?.swimDistanceM
            TriathlonTrendDiscipline.BIKE -> splits?.bikeDistanceM
            TriathlonTrendDiscipline.RUN -> splits?.runDistanceM
        }
        return if (discipline == TriathlonTrendDiscipline.TOTAL) {
            null
        } else if (explicit != null && explicit.isFinite() && explicit > 0.0) {
            explicit
        } else {
            standardTriathlonLegDistanceMeters(entry.distanceBucket, discipline)
        }
    }

    /**
     * Formats unit-aware leg pace or speed via canonical [PaceFormatter] / [SpeedFormatter]
     * (`Coding Standards §1.1`):
     * - Swim: `min/100m` (`METRIC`) or `min/100yd` (`IMPERIAL`)
     * - Bike: `km/h` (`METRIC`) or `mile/h` (`IMPERIAL`)
     * - Run: `min/km` (`METRIC`) or `min/mile` (`IMPERIAL`)
     * Returns `""` when [discipline] is [TriathlonTrendDiscipline.TOTAL] or leg distance/time is absent.
     */
    fun formatTriathlonLegPaceOrSpeed(
        entry: EvaluatedRaceEntry,
        discipline: TriathlonTrendDiscipline,
        unit: MyUnits,
        locale: Locale
    ): String {
        val timeMs = extractTriathlonDisciplineTimeMs(entry, discipline)
        val distanceM = resolveTriathlonLegDistanceMeters(entry, discipline)
        return if (timeMs == null || distanceM == null) {
            ""
        } else {
            when (discipline) {
                TriathlonTrendDiscipline.TOTAL -> ""
                TriathlonTrendDiscipline.SWIM -> formatSwimPaceWithUnits(timeMs, distanceM, unit)
                TriathlonTrendDiscipline.BIKE -> {
                    val unitMeters = if (unit == MyUnits.IMPERIAL) BANALService.METER_PER_MILE else METERS_PER_KM
                    val speedUserUnit = (distanceM / unitMeters) / (timeMs / MS_PER_HOUR)
                    SpeedFormatter().formatUserUnitWithUnits(speedUserUnit, unit, locale)
                }
                TriathlonTrendDiscipline.RUN -> {
                    val unitMeters = if (unit == MyUnits.IMPERIAL) BANALService.METER_PER_MILE else METERS_PER_KM
                    val paceMinPerUnit = (timeMs / MS_PER_MINUTE) / (distanceM / unitMeters)
                    PaceFormatter().formatPaceMinutesWithUnits(paceMinPerUnit, unit)
                }
            }
        }
    }

    /**
     * Formats Swim pace using canonical [PaceFormatter.formatPaceMinutes] with `min/100m`
     * (`METRIC`) or `min/100yd` (`IMPERIAL`).
     */
    fun formatSwimPaceWithUnits(
        timeMs: Long,
        distanceM: Double,
        unit: MyUnits
    ): String {
        if (timeMs <= 0L || !distanceM.isFinite() || distanceM <= 0.0) return ""
        val unitMeters = if (unit == MyUnits.IMPERIAL) METERS_PER_100YD else METERS_PER_100M
        val paceMinPer100 = (timeMs / MS_PER_MINUTE) / (distanceM / unitMeters)
        val suffix = if (unit == MyUnits.IMPERIAL) "min/100yd" else "min/100m"
        return "${PaceFormatter().formatPaceMinutes(paceMinPer100, unit)} $suffix"
    }

    private fun computeEvenYearTicks(
        minEpochSec: Long,
        maxEpochSec: Long,
        yearSpan: Int,
        target: Int
    ): List<ChartAxisTick>? {
        val maxYearTicks = minOf(target, yearSpan + 1).coerceAtLeast(MIN_ADAPTIVE_TICKS)
        // Prefer exact integer year-step counts (e.g. 9 yr -> 4 ticks of +3 yr; 6 yr -> 4 ticks of +2 yr)
        val exactCounts = (maxYearTicks downTo MIN_ADAPTIVE_TICKS).filter { count ->
            yearSpan % (count - 1) == 0
        }
        val orderedCounts = (exactCounts + (maxYearTicks downTo MIN_ADAPTIVE_TICKS)).distinct()
        val span = (maxEpochSec - minEpochSec).toDouble()
        for (count in orderedCounts) {
            val candidate = (0 until count).map { idx ->
                val frac = idx.toFloat() / (count - 1).toFloat()
                val epoch = minEpochSec + (span * frac).roundToLong()
                val year = Instant.ofEpochSecond(epoch).atZone(ZoneOffset.UTC).year
                ChartAxisTick(normalizedX = frac, label = year.toString())
            }
            if (candidate.map { it.label }.distinct().size == candidate.size) {
                return candidate
            }
        }
        return null
    }

    private fun findDistinctEvenTicks(
        minEpochSec: Long,
        maxEpochSec: Long,
        maxCount: Int,
        minCount: Int,
        labelForEpoch: (Long) -> String
    ): List<ChartAxisTick>? {
        val span = (maxEpochSec - minEpochSec).toDouble()
        for (count in maxCount downTo minCount) {
            val candidate = (0 until count).map { idx ->
                val frac = idx.toFloat() / (count - 1).toFloat()
                val epoch = minEpochSec + (span * frac).roundToLong()
                ChartAxisTick(normalizedX = frac, label = labelForEpoch(epoch))
            }
            if (candidate.map { it.label }.distinct().size == candidate.size) {
                return candidate
            }
        }
        return null
    }

    private fun standardTriathlonLegDistanceMeters(
        bucket: RaceDistanceBucket,
        discipline: TriathlonTrendDiscipline
    ): Double? = when (bucket) {
        RaceDistanceBucket.CAT_TRI_SPRINT -> when (discipline) {
            TriathlonTrendDiscipline.SWIM -> RaceDistanceCategory.DIST_TRI_SPRINT_SWIM_M
            TriathlonTrendDiscipline.BIKE -> RaceDistanceCategory.DIST_TRI_SPRINT_BIKE_M
            TriathlonTrendDiscipline.RUN -> RaceDistanceCategory.DIST_TRI_SPRINT_RUN_M
            TriathlonTrendDiscipline.TOTAL -> null
        }
        RaceDistanceBucket.CAT_TRI_OLYMPIC -> when (discipline) {
            TriathlonTrendDiscipline.SWIM -> RaceDistanceCategory.DIST_TRI_OLYMPIC_SWIM_M
            TriathlonTrendDiscipline.BIKE -> RaceDistanceCategory.DIST_TRI_OLYMPIC_BIKE_M
            TriathlonTrendDiscipline.RUN -> RaceDistanceCategory.DIST_TRI_OLYMPIC_RUN_M
            TriathlonTrendDiscipline.TOTAL -> null
        }
        RaceDistanceBucket.CAT_TRI_MIDDLE_70_3 -> when (discipline) {
            TriathlonTrendDiscipline.SWIM -> RaceDistanceCategory.DIST_TRI_MIDDLE_SWIM_M
            TriathlonTrendDiscipline.BIKE -> RaceDistanceCategory.DIST_TRI_MIDDLE_BIKE_M
            TriathlonTrendDiscipline.RUN -> RaceDistanceCategory.DIST_TRI_MIDDLE_RUN_M
            TriathlonTrendDiscipline.TOTAL -> null
        }
        RaceDistanceBucket.CAT_TRI_FULL -> when (discipline) {
            TriathlonTrendDiscipline.SWIM -> RaceDistanceCategory.DIST_TRI_FULL_SWIM_M
            TriathlonTrendDiscipline.BIKE -> RaceDistanceCategory.DIST_TRI_FULL_BIKE_M
            TriathlonTrendDiscipline.RUN -> RaceDistanceCategory.DIST_TRI_FULL_RUN_M
            TriathlonTrendDiscipline.TOTAL -> null
        }
        else -> null
    }
}
