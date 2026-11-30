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

package com.atrainingtracker.trainingtracker.domain.pauses

import kotlin.math.roundToLong

/**
 * Quasi-logarithmic, traffic-light-friendly duration buckets preventing long breaks from squishing
 * short stops in the Workout Details Pauses distribution chart (`REQ-WKO-043.1`, `ATT-9904`).
 *
 * Uses uniform half-open intervals `[minInclusiveSec, maxExclusiveSec)` for finite buckets and
 * `[900, ∞)` for [OVER_15M].
 */
enum class PauseDurationBucket(
    val minInclusiveSec: Long,
    val maxExclusiveSec: Long?
) {
    UNDER_15S(minInclusiveSec = 0L, maxExclusiveSec = 15L),
    S15_TO_30(minInclusiveSec = 15L, maxExclusiveSec = 30L),
    S30_TO_60(minInclusiveSec = 30L, maxExclusiveSec = 60L),
    M1_TO_2(minInclusiveSec = 60L, maxExclusiveSec = 120L),
    M2_TO_5(minInclusiveSec = 120L, maxExclusiveSec = 300L),
    M5_TO_15(minInclusiveSec = 300L, maxExclusiveSec = 900L),
    OVER_15M(minInclusiveSec = 900L, maxExclusiveSec = null);

    companion object {
        /**
         * Resolves the [PauseDurationBucket] for [durationSec] (clamping negative values to `0L`).
         */
        @JvmStatic
        fun fromDurationSec(durationSec: Long): PauseDurationBucket {
            val clamped = durationSec.coerceAtLeast(0L)
            return entries.firstOrNull { bucket ->
                bucket.maxExclusiveSec == null || clamped < bucket.maxExclusiveSec
            } ?: OVER_15M
        }
    }
}

/**
 * Aggregated counts and cumulative paused duration for one [PauseDurationBucket] (`REQ-WKO-043.1`).
 */
data class PauseDurationBucketStats(
    val bucket: PauseDurationBucket,
    val count: Int,
    val autoCount: Int,
    val manualCount: Int,
    val unknownCount: Int,
    val totalDurationSec: Long,
    val autoDurationSec: Long,
    val manualDurationSec: Long,
    val unknownDurationSec: Long
)

/**
 * Aggregated post-workout pause statistics and quasi-logarithmic distribution (`REQ-WKO-043.1`).
 */
data class WorkoutPauseStatistics(
    val chronologicalPauses: List<WorkoutPause>,
    val totalCount: Int,
    val autoCount: Int,
    val manualCount: Int,
    val unknownCount: Int,
    val totalPausedSec: Long,
    val pausedTimePercent: Double?,
    val minDurationSec: Long,
    val medianDurationSec: Double,
    val meanDurationSec: Double,
    val maxDurationSec: Long,
    val buckets: List<PauseDurationBucketStats>,
    val maxBucketCount: Int,
    val maxBucketDurationSec: Long
) {
    /** `true` when at least one pause carries an explicit [WorkoutPauseType.AUTO] or [WorkoutPauseType.MANUAL] type. */
    val hasExplicitTypes: Boolean
        get() = autoCount > 0 || manualCount > 0

    /** Rounded whole-second median duration for compact UI readouts. */
    val medianDurationRoundedSec: Long
        get() = medianDurationSec.roundToLong()

    /** Rounded whole-second average duration for compact UI readouts. */
    val meanDurationRoundedSec: Long
        get() = meanDurationSec.roundToLong()
}

/**
 * Pure-JVM calculator deriving [WorkoutPauseStatistics] from pauses returned by
 * `WorkoutPauseRepository` (`REQ-WKO-043.1`, `ATT-9904`).
 */
object WorkoutPauseStatisticsCalculator {
    private const val PERCENT_SCALE = 100.0
    private const val MIN_PERCENT = 0.0
    private const val MAX_PERCENT = 100.0

    /**
     * Computes comprehensive pause KPIs and quasi-logarithmic duration bucket distributions.
     *
     * Returns `null` when [pauses] is empty.
     *
     * @param pauses Unified pauses from `WorkoutPauseRepository` (explicit or retroactive).
     * @param totalElapsedTimeSec Total elapsed workout duration in seconds (`WorkoutData.totalTimeSec`).
     * @param activeTimeSec Optional active workout duration fallback when [totalElapsedTimeSec] is `<= 0L`.
     */
    @JvmStatic
    fun calculate(
        pauses: List<WorkoutPause>,
        totalElapsedTimeSec: Long,
        activeTimeSec: Long = 0L
    ): WorkoutPauseStatistics? {
        if (pauses.isEmpty()) return null

        val chronological = pauses.sortedWith(
            compareBy<WorkoutPause>({ it.startTimeMs }, { it.id })
        )
        val sortedDurations = chronological
            .map { it.durationSec.coerceAtLeast(0L) }
            .sorted()

        val totalCount = chronological.size
        val autoCount = chronological.count { it.pauseType == WorkoutPauseType.AUTO }
        val manualCount = chronological.count { it.pauseType == WorkoutPauseType.MANUAL }
        val unknownCount = chronological.count { it.pauseType == WorkoutPauseType.UNKNOWN }
        val totalPausedSec = sortedDurations.sum()

        val pausedTimePercent = calculatePausedPercent(
            totalPausedSec = totalPausedSec,
            totalElapsedTimeSec = totalElapsedTimeSec,
            activeTimeSec = activeTimeSec
        )

        val buckets = buildBuckets(chronological)

        return WorkoutPauseStatistics(
            chronologicalPauses = chronological,
            totalCount = totalCount,
            autoCount = autoCount,
            manualCount = manualCount,
            unknownCount = unknownCount,
            totalPausedSec = totalPausedSec,
            pausedTimePercent = pausedTimePercent,
            minDurationSec = sortedDurations.first(),
            medianDurationSec = calculateMedian(sortedDurations),
            meanDurationSec = totalPausedSec.toDouble() / totalCount.toDouble(),
            maxDurationSec = sortedDurations.last(),
            buckets = buckets,
            maxBucketCount = buckets.maxOfOrNull { it.count } ?: 0,
            maxBucketDurationSec = buckets.maxOfOrNull { it.totalDurationSec } ?: 0L
        )
    }

    private fun calculatePausedPercent(
        totalPausedSec: Long,
        totalElapsedTimeSec: Long,
        activeTimeSec: Long
    ): Double? {
        val denominatorSec = when {
            totalElapsedTimeSec > 0L -> maxOf(totalElapsedTimeSec, totalPausedSec)
            activeTimeSec > 0L -> activeTimeSec + totalPausedSec
            else -> 0L
        }
        return if (denominatorSec > 0L) {
            ((totalPausedSec.toDouble() / denominatorSec.toDouble()) * PERCENT_SCALE)
                .coerceIn(MIN_PERCENT, MAX_PERCENT)
        } else {
            null
        }
    }

    private fun calculateMedian(sortedDurations: List<Long>): Double {
        val size = sortedDurations.size
        val mid = size / 2
        return if (size % 2 == 1) {
            sortedDurations[mid].toDouble()
        } else {
            (sortedDurations[mid - 1] + sortedDurations[mid]).toDouble() / 2.0
        }
    }

    private fun buildBuckets(pauses: List<WorkoutPause>): List<PauseDurationBucketStats> {
        val grouped = pauses.groupBy { PauseDurationBucket.fromDurationSec(it.durationSec) }
        return PauseDurationBucket.entries.map { bucket ->
            val bucketPauses = grouped[bucket].orEmpty()
            var autoCount = 0
            var manualCount = 0
            var unknownCount = 0
            var autoSec = 0L
            var manualSec = 0L
            var unknownSec = 0L
            for (pause in bucketPauses) {
                val dur = pause.durationSec.coerceAtLeast(0L)
                when (pause.pauseType) {
                    WorkoutPauseType.AUTO -> {
                        autoCount++
                        autoSec += dur
                    }
                    WorkoutPauseType.MANUAL -> {
                        manualCount++
                        manualSec += dur
                    }
                    WorkoutPauseType.UNKNOWN -> {
                        unknownCount++
                        unknownSec += dur
                    }
                }
            }
            PauseDurationBucketStats(
                bucket = bucket,
                count = bucketPauses.size,
                autoCount = autoCount,
                manualCount = manualCount,
                unknownCount = unknownCount,
                totalDurationSec = autoSec + manualSec + unknownSec,
                autoDurationSec = autoSec,
                manualDurationSec = manualSec,
                unknownDurationSec = unknownSec
            )
        }
    }
}
