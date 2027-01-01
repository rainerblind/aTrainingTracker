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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.ParsedHrvContextTag
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.floor

private const val WELLNESS_WINDOW_DAYS_7 = 7
private const val WELLNESS_WINDOW_DAYS_14 = 14
private const val WELLNESS_WINDOW_DAYS_28 = 28

/**
 * Calendar window durations selectable inside the Fitness & Physiology Wellness tab (`REQ-HRV-056.2`).
 */
enum class WellnessTimeRange(val days: Int) {
    DAYS_7(WELLNESS_WINDOW_DAYS_7),
    DAYS_14(WELLNESS_WINDOW_DAYS_14),
    WEEKS_4(WELLNESS_WINDOW_DAYS_28)
}

/**
 * Settings-driven metric visibility configuration mirrored from Morning Check preferences (`REQ-HRV-056.3`).
 */
data class MorningWellnessVisibilityConfig(
    val showSleepDurationAndQuality: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_SLEEP_DURATION_AND_QUALITY,
    val showMorningEnergy: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_ENERGY,
    val showMuscleSoreness: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_MUSCLE_SORENESS,
    val showContextTags: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_CONTEXT_TAGS
) {
    val showSleepLane: Boolean
        get() = showSleepDurationAndQuality

    val showRatingsLane: Boolean
        get() = showSleepDurationAndQuality || showMorningEnergy || showMuscleSoreness

    val showContextLane: Boolean
        get() = showContextTags

    val hasAnyEnabled: Boolean
        get() = showSleepLane || showRatingsLane || showContextLane
}

/**
 * Color intensity band for quantified alcohol consumption (`Alcohol:1..4+` and legacy `"Alcohol"`)
 * in the Wellness context-tag strip (`REQ-HRV-056.4`).
 */
enum class AlcoholIntensity {
    MILD,
    MODERATE,
    HIGH
}

/**
 * Single calendar-day column inside [MorningWellnessTrendSeries] (`REQ-HRV-056.3`, `REQ-HRV-056.4`).
 *
 * Unlogged days inside the window are represented with `hasData = false` and null metric values so
 * all 3 chart lanes stay 1:1 horizontally aligned on the shared calendar X-axis.
 */
data class MorningWellnessDayPoint(
    val dateIso: String,
    val epochDay: Long,
    val hasData: Boolean,
    val sleepDurationMin: Int? = null,
    val sleepBedtimeMin: Int? = null,
    val sleepWakeMin: Int? = null,
    val sleepQuality1To5: Int? = null,
    val morningEnergy1To5: Int? = null,
    val muscleFeel1To5: Int? = null,
    val hasAlcohol: Boolean = false,
    val alcoholPortions: Int? = null,
    val alcoholIsPlus: Boolean = false,
    val alcoholIntensity: AlcoholIntensity? = null,
    val hasSick: Boolean = false,
    val hasInjured: Boolean = false,
    val hasTravel: Boolean = false,
    val hasRest: Boolean = false,
    val rawContextTags: String? = null
) {
    val sleepDurationHours: Float?
        get() = sleepDurationMin?.let { it / MINUTES_PER_HOUR }

    val alcoholBadgeLabel: String?
        get() = when {
            !hasAlcohol -> null
            alcoholPortions == null -> LEGACY_ALCOHOL_DOT
            alcoholIsPlus || alcoholPortions >= HrvContextTagCodec.MAX_ALCOHOL_PORTIONS ->
                "${HrvContextTagCodec.MAX_ALCOHOL_PORTIONS}+"
            else -> alcoholPortions.toString()
        }

    val hasAnyContextTag: Boolean
        get() = hasAlcohol || hasSick || hasInjured || hasTravel || hasRest

    companion object {
        private const val MINUTES_PER_HOUR = 60f
        private const val LEGACY_ALCOHOL_DOT = "•"
    }
}

/**
 * Complete projected time-series model for the 3-lane Morning Wellness chart (`REQ-HRV-056`).
 */
data class MorningWellnessTrendSeries(
    val timeRange: WellnessTimeRange,
    val visibility: MorningWellnessVisibilityConfig,
    val days: List<MorningWellnessDayPoint>,
    val sleepMaxHours: Float = DEFAULT_SLEEP_MAX_HOURS,
    val sleepTargetHours: Float = DEFAULT_SLEEP_TARGET_HOURS,
    val loggedDayCount: Int = 0,
    val defaultSelectedIndex: Int? = null
) {
    companion object {
        const val DEFAULT_SLEEP_TARGET_HOURS = 7.5f
        const val DEFAULT_SLEEP_MAX_HOURS = 10f
    }
}

/**
 * Pure-Kotlin projection engine mapping raw `HrvReadinessEntry` rows (including pure-wellness rows
 * with `rmssdMs == null && lnRmssd == null`) onto a fixed `7d / 14d / 28d` calendar grid with
 * settings-driven metric filtering, primary-entry deduplication, and hit-test helpers (`REQ-HRV-056`).
 */
object MorningWellnessTrendProjector {

    private const val MIN_RATING = 1
    private const val MAX_RATING = 5
    private const val ALCOHOL_MODERATE_PORTIONS = 2
    private const val ALCOHOL_HIGH_PORTIONS = 3
    private const val DEFAULT_SLEEP_MAX_HOURS = MorningWellnessTrendSeries.DEFAULT_SLEEP_MAX_HOURS
    private const val SLEEP_HEADROOM_HOURS = 0.5f
    private const val SLEEP_STEP_HOURS = 2f
    private const val MAX_SLEEP_AXIS_HOURS = 14f
    private const val MAX_SLOT_FRACTION = 0.9999f
    private const val X_TICK_COUNT_7D = 4
    private const val X_TICK_COUNT_14D = 4
    private const val X_TICK_COUNT_28D = 4

    /**
     * Returns `true` when [entry] carries at least one wellness value permitted by [visibility],
     * independent of whether HRV sensor fields (`rmssdMs` / `lnRmssd`) are populated (`REQ-HRV-056.3`).
     */
    fun hasVisibleWellnessData(
        entry: HrvReadinessEntry,
        visibility: MorningWellnessVisibilityConfig
    ): Boolean {
        val hasSleep = visibility.showSleepDurationAndQuality &&
            (entry.sleepDurationMin != null || entry.sleepQuality1To5 != null)
        val hasEnergy = visibility.showMorningEnergy && entry.morningEnergy1To5 != null
        val hasSoreness = visibility.showMuscleSoreness && entry.muscleSoreness1To5 != null
        val hasTags = visibility.showContextTags && entry.parsedContextTags.isNotEmpty()
        return hasSleep || hasEnergy || hasSoreness || hasTags
    }

    /**
     * Returns `true` if any row in [entries] carries at least one wellness field enabled in [visibility].
     */
    fun hasAnyWellnessEntries(
        entries: List<HrvReadinessEntry>,
        visibility: MorningWellnessVisibilityConfig
    ): Boolean = entries.any { hasVisibleWellnessData(it, visibility) }

    /**
     * Builds a calendar-aligned [MorningWellnessTrendSeries] spanning `[endDate - (days - 1), endDate]`.
     */
    fun buildSeries(
        entries: List<HrvReadinessEntry>,
        timeRange: WellnessTimeRange,
        visibility: MorningWellnessVisibilityConfig,
        endDate: LocalDate = LocalDate.now()
    ): MorningWellnessTrendSeries {
        val startDate = endDate.minusDays((timeRange.days - 1).toLong())
        val entriesByDate = entries.groupBy { it.dateIso }
        val days = ArrayList<MorningWellnessDayPoint>(timeRange.days)
        var maxSleepHoursSeen = 0f
        var loggedCount = 0
        var lastLoggedIdx: Int? = null

        for (offset in 0 until timeRange.days) {
            val date = startDate.plusDays(offset.toLong())
            val dateIso = date.toString()
            val selectedEntry = selectPrimaryWellnessEntry(entriesByDate[dateIso].orEmpty(), visibility)
            val point = toDayPoint(date = date, entry = selectedEntry, visibility = visibility)
            days.add(point)
            if (point.hasData) {
                loggedCount++
                lastLoggedIdx = offset
            }
            val sleepH = point.sleepDurationHours
            if (sleepH != null && sleepH > maxSleepHoursSeen) {
                maxSleepHoursSeen = sleepH
            }
        }

        return MorningWellnessTrendSeries(
            timeRange = timeRange,
            visibility = visibility,
            days = days,
            sleepMaxHours = resolveSleepAxisMaxHours(maxSleepHoursSeen),
            sleepTargetHours = MorningWellnessTrendSeries.DEFAULT_SLEEP_TARGET_HOURS,
            loggedDayCount = loggedCount,
            defaultSelectedIndex = lastLoggedIdx
        )
    }

    /**
     * Maps a touch X coordinate inside `[leftPad, leftPad + plotWidth]` to a valid day slot index.
     */
    fun findSlotIndexForX(
        touchX: Float,
        leftPad: Float,
        plotWidth: Float,
        dayCount: Int
    ): Int? {
        if (dayCount <= 0 || plotWidth <= 0f) return null
        val normalized = ((touchX - leftPad) / plotWidth).coerceIn(0f, MAX_SLOT_FRACTION)
        return floor(normalized * dayCount).toInt().coerceIn(0, dayCount - 1)
    }

    /**
     * Computes evenly spaced X-axis tick indices guaranteed to include both endpoints without crowding.
     */
    fun resolveXAxisTickIndices(timeRange: WellnessTimeRange, dayCount: Int): List<Int> = when {
        dayCount <= 0 -> emptyList()
        dayCount == 1 -> listOf(0)
        else -> {
            val targetTicks = when (timeRange) {
                WellnessTimeRange.DAYS_7 -> X_TICK_COUNT_7D
                WellnessTimeRange.DAYS_14 -> X_TICK_COUNT_14D
                WellnessTimeRange.WEEKS_4 -> X_TICK_COUNT_28D
            }.coerceAtMost(dayCount)
            val lastIndex = dayCount - 1
            (0 until targetTicks).map { step ->
                ((step.toFloat() / (targetTicks - 1).toFloat()) * lastIndex).toInt()
            }.distinct()
        }
    }

    /**
     * Classifies quantified alcohol portion counts (`1..4+` or legacy unquantified `null`) into
     * mild, moderate, or high visual intensity tiers (`REQ-HRV-056.4`).
     */
    fun classifyAlcoholIntensity(portions: Int?): AlcoholIntensity = when {
        portions == null || portions < ALCOHOL_MODERATE_PORTIONS -> AlcoholIntensity.MILD
        portions < ALCOHOL_HIGH_PORTIONS -> AlcoholIntensity.MODERATE
        else -> AlcoholIntensity.HIGH
    }

    private fun selectPrimaryWellnessEntry(
        dayEntries: List<HrvReadinessEntry>,
        visibility: MorningWellnessVisibilityConfig
    ): HrvReadinessEntry? {
        val candidates = dayEntries.filter { hasVisibleWellnessData(it, visibility) }
        return candidates.maxWithOrNull(
            compareBy<HrvReadinessEntry> { if (it.posture != HrvPosture.OVERNIGHT_WEARABLE) 1 else 0 }
                .thenBy { if (it.isPrimaryForDay) 1 else 0 }
                .thenBy { countVisibleFields(it, visibility) }
                .thenBy { it.timestampMs }
                .thenBy { it.id }
        )
    }

    private fun countVisibleFields(
        entry: HrvReadinessEntry,
        visibility: MorningWellnessVisibilityConfig
    ): Int {
        var count = 0
        if (visibility.showSleepDurationAndQuality && entry.sleepDurationMin != null) count++
        if (visibility.showSleepDurationAndQuality && entry.sleepQuality1To5 != null) count++
        if (visibility.showMorningEnergy && entry.morningEnergy1To5 != null) count++
        if (visibility.showMuscleSoreness && entry.muscleSoreness1To5 != null) count++
        if (visibility.showContextTags && entry.parsedContextTags.isNotEmpty()) count++
        return count
    }

    private fun toDayPoint(
        date: LocalDate,
        entry: HrvReadinessEntry?,
        visibility: MorningWellnessVisibilityConfig
    ): MorningWellnessDayPoint {
        if (entry == null) {
            return MorningWellnessDayPoint(
                dateIso = date.toString(),
                epochDay = date.toEpochDay(),
                hasData = false
            )
        }
        val sleepMin = if (visibility.showSleepDurationAndQuality) {
            entry.sleepDurationMin?.takeIf { it >= 0 }
        } else {
            null
        }
        val sleepBed = if (visibility.showSleepDurationAndQuality) entry.sleepBedtimeMin else null
        val sleepWake = if (visibility.showSleepDurationAndQuality) entry.sleepWakeMin else null
        val sleepQual = if (visibility.showSleepDurationAndQuality) {
            entry.sleepQuality1To5?.coerceIn(MIN_RATING, MAX_RATING)
        } else {
            null
        }
        val energy = if (visibility.showMorningEnergy) {
            entry.morningEnergy1To5?.coerceIn(MIN_RATING, MAX_RATING)
        } else {
            null
        }
        val muscleFeel = if (visibility.showMuscleSoreness) {
            entry.muscleFeel1To5
        } else {
            null
        }
        val tags = if (visibility.showContextTags) entry.parsedContextTags else emptyList()
        val alcoholTag = resolveAlcoholTag(tags)
        val hasAlcohol = alcoholTag != null
        return MorningWellnessDayPoint(
            dateIso = date.toString(),
            epochDay = date.toEpochDay(),
            hasData = true,
            sleepDurationMin = sleepMin,
            sleepBedtimeMin = sleepBed,
            sleepWakeMin = sleepWake,
            sleepQuality1To5 = sleepQual,
            morningEnergy1To5 = energy,
            muscleFeel1To5 = muscleFeel,
            hasAlcohol = hasAlcohol,
            alcoholPortions = alcoholTag?.count,
            alcoholIsPlus = alcoholTag?.isPlus == true,
            alcoholIntensity = alcoholTag?.let { classifyAlcoholIntensity(it.count) },
            hasSick = tags.any { it.key.equals(HrvContextTagCodec.TAG_SICK, ignoreCase = true) },
            hasInjured = tags.any { it.key.equals(HrvContextTagCodec.TAG_INJURED, ignoreCase = true) },
            hasTravel = tags.any { it.key.equals(HrvContextTagCodec.TAG_TRAVEL, ignoreCase = true) },
            hasRest = tags.any { it.key.equals(HrvContextTagCodec.TAG_REST, ignoreCase = true) },
            rawContextTags = if (visibility.showContextTags) entry.contextTags else null
        )
    }

    private fun resolveAlcoholTag(tags: List<ParsedHrvContextTag>): ParsedHrvContextTag? {
        val alcoholTags = tags.filter { it.key.equals(HrvContextTagCodec.TAG_ALCOHOL, ignoreCase = true) }
        return alcoholTags.firstOrNull { it.count != null } ?: alcoholTags.firstOrNull()
    }

    private fun resolveSleepAxisMaxHours(maxLoggedHours: Float): Float {
        if (maxLoggedHours <= DEFAULT_SLEEP_MAX_HOURS - SLEEP_HEADROOM_HOURS) {
            return DEFAULT_SLEEP_MAX_HOURS
        }
        val stepped = ceil((maxLoggedHours + SLEEP_HEADROOM_HOURS) / SLEEP_STEP_HOURS) * SLEEP_STEP_HOURS
        return stepped.coerceIn(DEFAULT_SLEEP_MAX_HOURS, MAX_SLEEP_AXIS_HOURS)
    }
}
