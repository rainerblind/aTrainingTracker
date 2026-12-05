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

package com.atrainingtracker.trainingtracker.ui.aftermath

/**
 * Canonical preset keys persisted in `RaceResults.distance_category` (`REQ-DAT-051.2`, `ATT-9025`, `ATT-10031`).
 */
object RaceDistanceCategory {
    const val CAT_5K: String = "5K"
    const val CAT_10K: String = "10K"
    const val CAT_HALF_MARATHON: String = "HALF_MARATHON"
    const val CAT_MARATHON: String = "MARATHON"
    const val CAT_40K_TT: String = "40K_TT"
    const val CAT_100K: String = "100K"
    const val CAT_150K: String = "150K"
    const val CAT_200K: String = "200K"
    const val CAT_CUSTOM: String = "CUSTOM"

    const val DIST_5K_M: Double = 5_000.0
    const val DIST_10K_M: Double = 10_000.0
    const val DIST_HALF_MARATHON_M: Double = 21_097.5
    const val DIST_MARATHON_M: Double = 42_195.0
    const val DIST_40K_M: Double = 40_000.0
    const val DIST_100K_M: Double = 100_000.0
    const val DIST_150K_M: Double = 150_000.0
    const val DIST_200K_M: Double = 200_000.0
}

/**
 * Official race result record persisted in the `RaceResults` companion table (`REQ-DAT-051.2`, `ATT-9025`).
 *
 * [workoutId] is nullable to future-proof standalone historical race entries without a linked
 * `WorkoutSummaries` row. All optional metadata fields default to `null` and round-trip as SQL `NULL`.
 */
data class RaceResult(
    val id: Long = -1L,
    val workoutId: Long? = null,
    val bSport: String? = null,
    val sportId: Long? = null,
    val raceDate: String? = null,
    val eventName: String? = null,
    val distanceCategory: String? = null,
    val officialDistanceM: Double? = null,
    val officialTimeMs: Long? = null,
    val placeOverall: Int? = null,
    val totalFinishers: Int? = null,
    val ageGroup: String? = null,
    val placeAgeGroup: Int? = null,
    val totalAgeGroupFinishers: Int? = null,
    val placeGender: Int? = null,
    val totalGenderFinishers: Int? = null,
    val bibNumber: String? = null,
    val resultsUrl: String? = null,
    val notes: String? = null
) {
    /**
     * Returns `true` when at least one FIT 2.0 core official race metadata field (`9..19`) is populated.
     */
    fun hasFitCoreMetadata(): Boolean =
        (officialDistanceM != null && officialDistanceM.isFinite() && officialDistanceM > 0.0) ||
            (officialTimeMs != null && officialTimeMs > 0L) ||
            !distanceCategory.isNullOrBlank() ||
            (placeOverall != null && placeOverall > 0) ||
            (totalFinishers != null && totalFinishers > 0) ||
            !ageGroup.isNullOrBlank() ||
            (placeAgeGroup != null && placeAgeGroup > 0) ||
            (totalAgeGroupFinishers != null && totalAgeGroupFinishers > 0) ||
            (placeGender != null && placeGender > 0) ||
            (totalGenderFinishers != null && totalGenderFinishers > 0) ||
            !bibNumber.isNullOrBlank()
}
