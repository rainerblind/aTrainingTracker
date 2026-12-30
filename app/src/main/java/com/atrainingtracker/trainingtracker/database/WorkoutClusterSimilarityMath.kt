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
 */

package com.atrainingtracker.trainingtracker.database

import kotlin.math.ln

/**
 * Pure-JVM mathematical helpers for route cluster similarity gating, tie-breaking, and
 * drift-resistant distance centroid updates (`REQ-SET-065`, `ATT-9791`).
 */
internal object WorkoutClusterSimilarityMath {
    const val MIN_VERTICAL_RELIEF_M = 25.0
    private const val MIN_VALID_ALTITUDE_M = -500.0

    const val HIT_COUNT_TIEBREAKER_MAX_BONUS = 0.06
    const val HIT_COUNT_TIEBREAKER_MIN_HITS = 5
    const val HIT_COUNT_TIEBREAKER_FULL_SCALE_HITS = 100.0
    const val HIT_COUNT_TIEBREAKER_TAPER_START_SCORE = 0.50
    const val HIT_COUNT_TIEBREAKER_SCORE_CEILING = 0.85

    const val REF_DISTANCE_EWMA_MIN_ALPHA = 0.10
    const val REF_DISTANCE_MAX_STEP_RATIO = 0.35
    private const val EXACT_NAME_MATCH_MULTIPLIER = 0.5

    /**
     * Pre-compiled regex stripping trailing hit/variant counters (`#N`, `var N`) shared across
     * cluster name comparison and corridor variant naming (`REQ-STB-028.5`, `ATT-9827`).
     */
    internal val TRAILING_VARIANT_REGEX = Regex(" (?:# ?|var )\\d+$", RegexOption.IGNORE_CASE)

    /**
     * Returns whether altitude extrema scoring should be active for a workout's elevation span.
     *
     * When both [minAltValue] and [maxAltValue] are `null` (legacy/unspecified caller), returns `true`
     * to preserve backward-compatible `REQ-SET-065` 6-term scoring. When elevation bounds are supplied,
     * partial nulls, non-finite values (`NaN`/`Infinity`), implausible negative altitudes (`< -500 m`),
     * inverted bounds (`max < min`), or flat routes (`max - min < 25.0 m`) return `false`.
     */
    fun hasSufficientVerticalRelief(minAltValue: Double?, maxAltValue: Double?): Boolean =
        when {
            minAltValue == null && maxAltValue == null -> true
            minAltValue == null || maxAltValue == null -> false
            !minAltValue.isFinite() || !maxAltValue.isFinite() -> false
            minAltValue < MIN_VALID_ALTITUDE_M || maxAltValue < MIN_VALID_ALTITUDE_M -> false
            else -> (maxAltValue - minAltValue) >= MIN_VERTICAL_RELIEF_M
        }

    /**
     * Computes a strictly bounded (`<= 0.06`), log-scaled preference bonus for established clusters
     * (`hitCount > 5`) when [baseScore] indicates a spatially close match (`< 0.85`), smoothly tapering
     * to `0.0` across `[0.50, 0.85]` so unrelated clusters can never be pulled across matching thresholds.
     */
    fun computeHitCountTieBreakerBonus(hitCount: Int, baseScore: Double): Double {
        val eligible = hitCount > HIT_COUNT_TIEBREAKER_MIN_HITS &&
            baseScore.isFinite() &&
            baseScore > 0.0 &&
            baseScore < HIT_COUNT_TIEBREAKER_SCORE_CEILING
        if (!eligible) return 0.0
        val hitFactor = (
            ln(hitCount.toDouble() / HIT_COUNT_TIEBREAKER_MIN_HITS) /
                ln(HIT_COUNT_TIEBREAKER_FULL_SCALE_HITS / HIT_COUNT_TIEBREAKER_MIN_HITS)
            ).coerceIn(0.0, 1.0)
        val spatialGate = if (baseScore <= HIT_COUNT_TIEBREAKER_TAPER_START_SCORE) {
            1.0
        } else {
            ((HIT_COUNT_TIEBREAKER_SCORE_CEILING - baseScore) /
                (HIT_COUNT_TIEBREAKER_SCORE_CEILING - HIT_COUNT_TIEBREAKER_TAPER_START_SCORE))
                .coerceIn(0.0, 1.0)
        }
        return HIT_COUNT_TIEBREAKER_MAX_BONUS * hitFactor * spatialGate
    }

    private const val DEFAULT_TOL_DISTANCE_RATIO = 0.25

    /**
     * Computes normalized distance ratio term against [refDistance] with zero-distance and
     * non-positive/non-finite tolerance guards (`REQ-STB-064.4`).
     */
    fun computeDistanceRatio(distance: Double, refDistance: Double, tolDistance: Double): Double {
        val safeTol = if (tolDistance.isFinite() && tolDistance > 0.0) tolDistance else DEFAULT_TOL_DISTANCE_RATIO
        return when {
            refDistance > 0.0 -> kotlin.math.abs(distance - refDistance) / refDistance / safeTol
            distance == 0.0 -> 0.0
            else -> 1.0
        }
    }

    /**
     * Normalizes a workout or cluster name by stripping trailing hit/variant counters (`#N`, `var N`).
     */
    fun normalizeComparisonName(name: String): String =
        name.replace(TRAILING_VARIANT_REGEX, "").trim().lowercase(java.util.Locale.ROOT)

    /**
     * Applies the bounded hit-count tie-breaker followed by the 0.5x exact-name bonus.
     */
    fun applyTieBreakerAndNameBonus(
        baseScore: Double,
        hitCount: Int,
        workoutName: String?,
        clusterName: String
    ): Double {
        val tieAdjusted = (baseScore - computeHitCountTieBreakerBonus(hitCount, baseScore)).coerceAtLeast(0.0)
        val matchesName = workoutName != null && normalizeComparisonName(workoutName).let {
            it.isNotEmpty() && it == normalizeComparisonName(clusterName)
        }
        return if (matchesName) tieAdjusted * EXACT_NAME_MATCH_MULTIPLIER else tieAdjusted
    }

    /**
     * Computes an outlier-clamped, recency-weighted `refDistance` update without schema changes.
     * Uses exact arithmetic mean (`1 / (hitCount + 1)`) for small clusters (`hitCount < 10`) and
     * enforces an EWMA floor (`alpha >= 0.10`) plus `±35%` step clamping for `hitCount >= 2` so
     * gradual sensor/shortcut drift adapts cleanly while single distance spikes cannot skew clusters.
     */
    fun computeUpdatedRefDistance(
        currentRefDistance: Double,
        currentHitCount: Int,
        newDistance: Double
    ): Double = when {
        !newDistance.isFinite() || newDistance <= 0.0 -> currentRefDistance
        currentHitCount <= 0 || !currentRefDistance.isFinite() || currentRefDistance <= 0.0 -> newDistance
        else -> {
            val boundedDistance = if (currentHitCount >= 2) {
                newDistance.coerceIn(
                    currentRefDistance * (1.0 - REF_DISTANCE_MAX_STEP_RATIO),
                    currentRefDistance * (1.0 + REF_DISTANCE_MAX_STEP_RATIO)
                )
            } else {
                newDistance
            }
            val alpha = maxOf(1.0 / (currentHitCount + 1), REF_DISTANCE_EWMA_MIN_ALPHA)
            currentRefDistance * (1.0 - alpha) + boundedDistance * alpha
        }
    }
}
