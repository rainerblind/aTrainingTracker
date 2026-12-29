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

import kotlin.math.floor
import kotlin.math.roundToInt

private const val PERCENT_FULL = 100.0
private const val MAX_LAP_PERCENT_INT = 99
private const val MIN_SPAN_EPSILON = 1e-9

/**
 * Multi-lap Earth Equator progress breakdown preventing flat 100% clamping on veteran archives
 * (`REQ-SPT-005`, `REQ-SPT-006`, `ATT-10017`).
 */
data class EquatorLapProgress(
    val totalPercentage: Double,
    val completedLaps: Int,
    val nextLapTarget: Int,
    val currentLapFraction: Float,
    val currentLapPercent: Int
) {
    val isMultiLap: Boolean get() = completedLaps >= 1
}

/**
 * Evaluated milestone progression across an ascending multi-tier trophy ladder
 * (`REQ-SPT-003`, `ATT-10017`).
 */
data class ProgressiveTierProgress(
    val tierLevel: Int,
    val maxTierLevel: Int,
    val currentThreshold: Double?,
    val nextThreshold: Double?,
    val fractionToNext: Float,
    val remainingToNext: Double
) {
    val isUnlocked: Boolean get() = tierLevel >= 1
    val isMaxTier: Boolean get() = maxTierLevel > 0 && tierLevel >= maxTierLevel
}

/**
 * Pure threshold definitions and deterministic math for multi-lap Equator progress and
 * progressive multi-tier cumulative trophy ladders (`REQ-SPT-003`, `REQ-SPT-005`, `REQ-SPT-006`, `ATT-10017`).
 */
object SportingJourneyTierCatalog {

    const val MOON_DISTANCE_KM = 384_400.0

    val WORLD_DISTANCE_TIER_KM: List<Double> = listOf(
        SportingJourneyCalculator.HALF_WAY_WORLD_KM,
        SportingJourneyCalculator.EARTH_EQUATOR_KM,
        SportingJourneyCalculator.EARTH_EQUATOR_KM * 2.0,
        SportingJourneyCalculator.EARTH_EQUATOR_KM * 3.0,
        SportingJourneyCalculator.EARTH_EQUATOR_KM * 5.0,
        MOON_DISTANCE_KM
    )

    val EVEREST_TIER_MULTIPLES: List<Int> = listOf(1, 5, 10, 25, 50, 100)
    val EVEREST_TIER_METERS: List<Double> = EVEREST_TIER_MULTIPLES.map { mult ->
        mult * SportingJourneyCalculator.MOUNT_EVEREST_METERS
    }

    val CRANKS_TIER_MILLIONS: List<Int> = listOf(1, 5, 10, 25, 50)
    val CRANKS_TIER_REVS: List<Double> = CRANKS_TIER_MILLIONS.map { m ->
        m.toDouble() * SportingJourneyCalculator.MILLION_CRANKS_REVS.toDouble()
    }

    val POWER_PLANT_TIER_KWH: List<Double> = listOf(60.0, 150.0, 300.0, 600.0, 1_000.0)
    val PIONEER_TIER_YEARS: List<Int> = listOf(1, 3, 5, 10, 15)
    val PIONEER_TIER_DAYS: List<Double> = PIONEER_TIER_YEARS.map { yr ->
        (yr.toLong() * SportingJourneyCalculator.PIONEER_DAYS).toDouble()
    }

    // Preserves existing >= 1 Tier-1 unlock while adding veteran milestones 5 -> 25 -> 100 -> 250 -> 500
    val DAWN_PATROL_TIER_STARTS: List<Int> = listOf(1, 5, 25, 100, 250, 500)
    val STREAK_TIER_WEEKS: List<Int> = listOf(12, 26, 52, 104)
    val ROUTE_MASTER_TIER_LOOPS: List<Int> = listOf(10, 25, 50, 100, 250)
    val RACE_TIER_COUNTS: List<Int> = listOf(1, 5, 10, 25, 50)
    val PODIUM_TIER_COUNTS: List<Int> = listOf(1, 5, 10, 25, 50)
    val EPIC_TIER_COUNTS: List<Int> = listOf(1, 5, 10, 25, 50)

    /**
     * Breaks [equatorPercentage] into completed circumference laps and fractional progress along
     * Lap `N + 1` so veteran totals above `100%` never clamp flat (`ATT-10017`).
     */
    fun calculateEquatorLapProgress(equatorPercentage: Double): EquatorLapProgress {
        if (!equatorPercentage.isFinite() || equatorPercentage <= 0.0) {
            return EquatorLapProgress(
                totalPercentage = 0.0,
                completedLaps = 0,
                nextLapTarget = 1,
                currentLapFraction = 0f,
                currentLapPercent = 0
            )
        }
        val completedLaps = floor(equatorPercentage / PERCENT_FULL).toInt().coerceAtLeast(0)
        val lapRemainderPct = (equatorPercentage - completedLaps * PERCENT_FULL).coerceIn(0.0, PERCENT_FULL)
        val currentLapFraction = (lapRemainderPct / PERCENT_FULL).toFloat().coerceIn(0f, 1f)
        val currentLapPercent = lapRemainderPct.roundToInt().coerceIn(0, MAX_LAP_PERCENT_INT)
        return EquatorLapProgress(
            totalPercentage = equatorPercentage,
            completedLaps = completedLaps,
            nextLapTarget = completedLaps + 1,
            currentLapFraction = currentLapFraction,
            currentLapPercent = currentLapPercent
        )
    }

    /**
     * Evaluates [currentValue] against an ascending list of milestone [thresholds].
     *
     * When Tier `k` (`1 <= k < N`) is unlocked, `fractionToNext` measures within-tier segment
     * progress `(currentValue - prevThreshold) / (nextThreshold - prevThreshold)` in `[0f..1f]`,
     * while `remainingToNext` holds the exact remaining delta `nextThreshold - currentValue`.
     */
    fun evaluateProgressiveTier(
        currentValue: Double,
        thresholds: List<Double>,
        forceMinTier: Int = 0
    ): ProgressiveTierProgress {
        require(thresholds.isNotEmpty()) { "Progressive tier thresholds must not be empty" }
        val safeValue = if (currentValue.isFinite()) currentValue.coerceAtLeast(0.0) else 0.0
        val maxTier = thresholds.size
        val earnedByValue = thresholds.count { safeValue >= it }
        val tierLevel = maxOf(earnedByValue, forceMinTier.coerceIn(0, maxTier))

        return when {
            tierLevel <= 0 -> {
                val firstTarget = thresholds.first()
                ProgressiveTierProgress(
                    tierLevel = 0,
                    maxTierLevel = maxTier,
                    currentThreshold = null,
                    nextThreshold = firstTarget,
                    fractionToNext = SportingJourneyCalculator.calculateProgressFraction(safeValue, firstTarget),
                    remainingToNext = (firstTarget - safeValue).coerceAtLeast(0.0)
                )
            }
            tierLevel >= maxTier -> ProgressiveTierProgress(
                tierLevel = maxTier,
                maxTierLevel = maxTier,
                currentThreshold = thresholds.last(),
                nextThreshold = null,
                fractionToNext = 1f,
                remainingToNext = 0.0
            )
            else -> {
                val prev = thresholds[tierLevel - 1]
                val next = thresholds[tierLevel]
                val span = (next - prev).coerceAtLeast(MIN_SPAN_EPSILON)
                val gainedInTier = (safeValue - prev).coerceAtLeast(0.0)
                ProgressiveTierProgress(
                    tierLevel = tierLevel,
                    maxTierLevel = maxTier,
                    currentThreshold = prev,
                    nextThreshold = next,
                    fractionToNext = (gainedInTier / span).toFloat().coerceIn(0f, 1f),
                    remainingToNext = (next - safeValue).coerceAtLeast(0.0)
                )
            }
        }
    }

    /**
     * Convenience overload for integer count ladders.
     */
    fun evaluateProgressiveIntTier(
        currentCount: Int,
        thresholds: List<Int>,
        forceMinTier: Int = 0
    ): ProgressiveTierProgress = evaluateProgressiveTier(
        currentValue = currentCount.coerceAtLeast(0).toDouble(),
        thresholds = thresholds.map { it.toDouble() },
        forceMinTier = forceMinTier
    )
}
