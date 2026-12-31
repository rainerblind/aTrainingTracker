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

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import java.util.Locale

/**
 * Race-domain sport categories persisted in `RaceResults.bSport` (`REQ-REV-027.1`, `ATT-10032`).
 *
 * Intentionally decoupled from [BSportType] (whose 2-bit ordinal bitmask in `BSportType.or()`
 * governs sensor/tracking profiles) while maintaining 100% storage parity with legacy
 * `"RUN"`, `"BIKE"`, and `"UNKNOWN"` rows. Canonical chip ordering places specific sports first
 * and [OTHER] strictly on the far right (`Design Guidelines §1.2`).
 */
enum class RaceSportType(
    val storageKey: String,
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val iconResId: Int
) {
    RUN("RUN", R.string.race_history_sport_run, R.drawable.bsport_run),
    BIKE("BIKE", R.string.race_history_sport_bike, R.drawable.bsport_bike),
    TRIATHLON("TRIATHLON", R.string.race_history_sport_triathlon, R.drawable.bsport_triathlon),
    OTHER("UNKNOWN", R.string.race_history_sport_other, R.drawable.bsport_other);

    /** Maps to the nearest [BSportType] for legacy queries (e.g. same-day workout prioritization). */
    fun toPreferredBSportType(): BSportType = when (this) {
        RUN -> BSportType.RUN
        BIKE -> BSportType.BIKE
        TRIATHLON, OTHER -> BSportType.UNKNOWN
    }

    companion object {
        /** Canonical display order: specific sports first, `Other` strictly far right (§1.2). */
        val CANONICAL_ORDER: List<RaceSportType> = listOf(RUN, BIKE, TRIATHLON, OTHER)

        fun fromBSportType(bSportType: BSportType?): RaceSportType = when (bSportType) {
            BSportType.RUN -> RUN
            BSportType.BIKE -> BIKE
            BSportType.UNKNOWN, BSportType.CONFLICT, null -> OTHER
        }

        fun fromStorageKey(raw: String?, fallback: BSportType? = null): RaceSportType =
            when (raw?.trim()?.uppercase(Locale.US)) {
                "RUN", "RUNNING" -> RUN
                "BIKE", "CYCLING", "RIDE" -> BIKE
                "TRIATHLON", "TRI" -> TRIATHLON
                "UNKNOWN", "OTHER" -> OTHER
                else -> fromBSportType(fallback)
            }
    }
}

/** Compatibility alias for relocated `repositories.TriathlonSplits` (`REQ-ARC-011.1`). */
typealias TriathlonSplits = com.atrainingtracker.trainingtracker.repositories.TriathlonSplits

/**
 * Canonical preset keys persisted in `RaceResults.distance_category` (`REQ-DAT-051.2`, `REQ-REV-027.2`).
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
    const val CAT_TRI_SPRINT: String = "TRI_SPRINT"
    const val CAT_TRI_OLYMPIC: String = "TRI_OLYMPIC"
    const val CAT_TRI_MIDDLE_70_3: String = "TRI_MIDDLE_70_3"
    const val CAT_TRI_FULL: String = "TRI_FULL"
    const val CAT_CUSTOM: String = "CUSTOM"

    const val DIST_5K_M: Double = 5_000.0
    const val DIST_10K_M: Double = 10_000.0
    const val DIST_HALF_MARATHON_M: Double = 21_097.5
    const val DIST_MARATHON_M: Double = 42_195.0
    const val DIST_40K_M: Double = 40_000.0
    const val DIST_100K_M: Double = 100_000.0
    const val DIST_150K_M: Double = 150_000.0
    const val DIST_200K_M: Double = 200_000.0

    const val DIST_TRI_SPRINT_SWIM_M: Double = 750.0
    const val DIST_TRI_SPRINT_BIKE_M: Double = 20_000.0
    const val DIST_TRI_SPRINT_RUN_M: Double = 5_000.0
    const val DIST_TRI_SPRINT_TOTAL_M: Double = 25_750.0
    const val DIST_TRI_OLYMPIC_SWIM_M: Double = 1_500.0
    const val DIST_TRI_OLYMPIC_BIKE_M: Double = 40_000.0
    const val DIST_TRI_OLYMPIC_RUN_M: Double = 10_000.0
    const val DIST_TRI_OLYMPIC_TOTAL_M: Double = 51_500.0
    const val DIST_TRI_MIDDLE_SWIM_M: Double = 1_900.0
    const val DIST_TRI_MIDDLE_BIKE_M: Double = 90_000.0
    const val DIST_TRI_MIDDLE_RUN_M: Double = 21_100.0
    const val DIST_TRI_MIDDLE_TOTAL_M: Double = 113_000.0
    const val DIST_TRI_FULL_SWIM_M: Double = 3_800.0
    const val DIST_TRI_FULL_BIKE_M: Double = 180_000.0
    const val DIST_TRI_FULL_RUN_M: Double = 42_200.0
    const val DIST_TRI_FULL_TOTAL_M: Double = 226_000.0
}

/** Compatibility alias for relocated `repositories.RaceResult` (`REQ-ARC-011.1`). */
typealias RaceResult = com.atrainingtracker.trainingtracker.repositories.RaceResult
