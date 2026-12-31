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

/**
 * Optional leg and transition splits for Triathlon races (`REQ-REV-027.1`, `REQ-ARC-011.1`, `ATT-10032`).
 *
 * All fields are nullable and stored in canonical SI units (milliseconds and meters) so partial
 * entries round-trip cleanly as SQL `NULL`.
 */
data class TriathlonSplits(
    val swimTimeMs: Long? = null,
    val swimDistanceM: Double? = null,
    val t1TimeMs: Long? = null,
    val bikeTimeMs: Long? = null,
    val bikeDistanceM: Double? = null,
    val t2TimeMs: Long? = null,
    val runTimeMs: Long? = null,
    val runDistanceM: Double? = null
) {
    fun hasAnySplit(): Boolean =
        hasAnySplitTime() ||
            listOfNotNull(swimDistanceM, bikeDistanceM, runDistanceM).any { it.isFinite() && it > 0.0 }

    fun hasAnySplitTime(): Boolean =
        listOfNotNull(swimTimeMs, t1TimeMs, bikeTimeMs, t2TimeMs, runTimeMs).any { it > 0L }

    fun populatedTimeCount(): Int = listOf(swimTimeMs, t1TimeMs, bikeTimeMs, t2TimeMs, runTimeMs)
        .count { it != null && it > 0L }

    /** Sum of all populated positive leg & transition split times in ms, or `null` if none. */
    fun totalSplitsTimeMs(): Long? {
        val parts = listOfNotNull(
            swimTimeMs?.takeIf { it > 0L },
            t1TimeMs?.takeIf { it > 0L },
            bikeTimeMs?.takeIf { it > 0L },
            t2TimeMs?.takeIf { it > 0L },
            runTimeMs?.takeIf { it > 0L }
        )
        return if (parts.isEmpty()) null else parts.sum()
    }
}

/** Official race result persisted in `RaceResults` (`REQ-DAT-051.2`, `REQ-REV-027.1`, `REQ-ARC-011.1`). */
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
    val notes: String? = null,
    val triathlonSplits: TriathlonSplits? = null
) {
    fun hasAnyTriathlonSplit(): Boolean = triathlonSplits?.hasAnySplit() == true

    fun isTriathlon(): Boolean =
        bSport?.trim().equals(TRIATHLON_STORAGE_KEY, ignoreCase = true)

    /** Returns `true` when at least one FIT 2.0 race metadata field (`9..28`) is populated. */
    fun hasFitCoreMetadata(): Boolean {
        val hasDistance = officialDistanceM != null && officialDistanceM.isFinite() && officialDistanceM > 0.0
        val hasTime = officialTimeMs != null && officialTimeMs > 0L
        val hasPositiveRank = listOf(
            placeOverall,
            totalFinishers,
            placeAgeGroup,
            totalAgeGroupFinishers,
            placeGender,
            totalGenderFinishers
        ).any { it != null && it > 0 }
        val hasLabel = listOf(distanceCategory, ageGroup, bibNumber).any { !it.isNullOrBlank() }
        return hasDistance || hasTime || hasPositiveRank || hasLabel || hasAnyTriathlonSplit() || isTriathlon()
    }

    companion object {
        private const val TRIATHLON_STORAGE_KEY: String = "TRIATHLON"
    }
}
