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

/**
 * Aggregated workout activity for a single local start hour (`0..23`) (`REQ-SPT-008.1`, `ATT-9839`).
 */
data class SportingHourlyBucket(
    val hour: Int,
    val workoutCount: Int = 0,
    val activeHours: Double = 0.0
)

/**
 * Aggregated workout count for a single day of the week (`0 = Sunday .. 6 = Saturday`, SQLite `%w`)
 * (`REQ-SPT-008.1`, `ATT-9839`).
 */
data class SportingWeekdayBucket(
    val dayOfWeek: Int,
    val workoutCount: Int = 0
)

/**
 * Four-part circadian split across Dawn (`05..08`), Day (`09..16`), Dusk (`17..20`), and
 * Night (`21..04`) (`REQ-SPT-008.1`, `ATT-9839`).
 */
data class SportingDayPeriodSplit(
    val dawnCount: Int = 0,
    val dayCount: Int = 0,
    val duskCount: Int = 0,
    val nightCount: Int = 0
) {
    val totalCount: Int get() = dawnCount + dayCount + duskCount + nightCount
}

/**
 * Hamilton (largest-remainder) integer percentages (`0..100`, summing to `100` whenever
 * `totalCount > 0`, with zero-count periods strictly `0%`) (`REQ-SPT-008.1`, `ATT-9839`).
 */
data class SportingDayPeriodPercentages(
    val dawnPct: Int = 0,
    val dayPct: Int = 0,
    val duskPct: Int = 0,
    val nightPct: Int = 0
) {
    val totalPct: Int get() = dawnPct + dayPct + duskPct + nightPct
}

/**
 * Complete 24-hour and 7-day circadian training distribution (`REQ-SPT-008.1`, `ATT-9839`).
 */
data class SportingCircadianDistribution(
    val hourlyBuckets: List<SportingHourlyBucket> = emptyList(),
    val weekdayBuckets: List<SportingWeekdayBucket> = emptyList(),
    val peakHour: Int? = null,
    val peakHourCount: Int = 0,
    val dayPeriodSplit: SportingDayPeriodSplit = SportingDayPeriodSplit()
) {
    val totalWorkouts: Int get() = hourlyBuckets.sumOf { it.workoutCount }
    val hasContent: Boolean get() = totalWorkouts > 0 && hourlyBuckets.isNotEmpty()
}

/**
 * Selectable Y-axis metric for the Training Rhythm & Year-over-Year bar chart (`REQ-SPT-008.2`, `ATT-9839`).
 */
enum class SportingRhythmMetric {
    DISTANCE,
    HOURS,
    WORKOUTS
}

/**
 * Single bar entry in the monthly (`key = 1..12`) or chronological yearly (`key = year`) rhythm chart
 * (`REQ-SPT-008.2`, `ATT-9839`).
 */
data class SportingRhythmBucket(
    val key: Int,
    val isMonthly: Boolean,
    val distanceKm: Double = 0.0,
    val activeHours: Double = 0.0,
    val workoutCount: Int = 0
) {
    fun metricValue(metric: SportingRhythmMetric): Double = when (metric) {
        SportingRhythmMetric.DISTANCE -> distanceKm
        SportingRhythmMetric.HOURS -> activeHours
        SportingRhythmMetric.WORKOUTS -> workoutCount.toDouble()
    }
}

/**
 * Context-aware temporal rhythm series (12 months for [SportingHorizon.Year] or chronological
 * years for [SportingHorizon.AllTime]) (`REQ-SPT-008.2`, `ATT-9839`).
 */
data class SportingRhythmSeries(
    val isMonthly: Boolean = false,
    val buckets: List<SportingRhythmBucket> = emptyList()
) {
    val hasContent: Boolean
        get() = buckets.any { it.workoutCount > 0 || it.distanceKm > 0.0 || it.activeHours > 0.0 }
}

/**
 * Canonical real-world vertical benchmark identifiers for the Alpine Elevation Silhouette
 * (`REQ-SPT-008.3`, `ATT-9839`).
 */
enum class ElevationLandmarkKind {
    MONT_BLANC,
    MT_EVEREST,
    COMMERCIAL_CRUISE,
    STRATOSPHERE,
    KARMAN_LINE,
    EVEREST_MULTIPLE
}

/**
 * Horizontal reference marker plotted across the Alpine Elevation Silhouette (`REQ-SPT-008.3`, `ATT-9839`).
 */
data class SportingElevationLandmark(
    val kind: ElevationLandmarkKind,
    val altitudeMeters: Int,
    val everestMultiple: Int = 1,
    val reached: Boolean = false
)

/**
 * Single highest recorded altitude point queried from `ExtremumValues` (`ALTITUDE` `MAX`)
 * (`REQ-SPT-008.3`, `ATT-9839`).
 */
data class SportingHighestAltitudePoint(
    val altitudeMeters: Int,
    val workoutId: Long,
    val workoutName: String,
    val dateFormatted: String
)

/**
 * Scaled vertical silhouette state for the Alpine Elevation chart (`REQ-SPT-008.3`, `ATT-9839`).
 * Omitted completely when [totalElevationM] is `<= 0`.
 */
data class SportingElevationProfileData(
    val totalElevationM: Int = 0,
    val scaleMaxMeters: Double = 0.0,
    val everestMultiplier: Double = 0.0,
    val landmarks: List<SportingElevationLandmark> = emptyList(),
    val highestAltitudePoint: SportingHighestAltitudePoint? = null
) {
    val hasContent: Boolean get() = totalElevationM > 0 && scaleMaxMeters > 0.0
}

/**
 * Aggregate container for the three custom Jetpack Compose `Canvas` visualizations in
 * My Sporting Journey (`REQ-SPT-008`, `ATT-9839`).
 */
data class SportingVisualChartsData(
    val circadian: SportingCircadianDistribution = SportingCircadianDistribution(),
    val rhythm: SportingRhythmSeries = SportingRhythmSeries(),
    val elevation: SportingElevationProfileData? = null
)
