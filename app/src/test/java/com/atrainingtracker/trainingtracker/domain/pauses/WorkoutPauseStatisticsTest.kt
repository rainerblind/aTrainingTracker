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

import com.atrainingtracker.trainingtracker.testing.Tst

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [PauseDurationBucket] and [WorkoutPauseStatisticsCalculator]
 * (`TST-WKO-043.1`, `REQ-WKO-043.1`, `ATT-9904`).
 */
class WorkoutPauseStatisticsTest {

    private fun pause(
        id: Long,
        type: WorkoutPauseType,
        startTimeMs: Long,
        durationSec: Long,
        distanceM: Double? = null
    ) = WorkoutPause(
        id = id,
        workoutId = 9904L,
        pauseType = type,
        startTimeMs = startTimeMs,
        endTimeMs = startTimeMs + durationSec * 1_000L,
        durationSec = durationSec,
        distanceM = distanceM
    )

    @Test
    @Tst("TST-WKO-043.1")
    fun testCalculate_emptyPausesReturnsNull_TST_WKO_043_1() {
        assertNull(WorkoutPauseStatisticsCalculator.calculate(emptyList(), totalElapsedTimeSec = 3_600L))
    }

    @Test
    @Tst("TST-WKO-043.1")
    fun testCalculate_singlePause_minMedianMeanMaxAndPercent_TST_WKO_043_1() {
        val single = listOf(pause(1L, WorkoutPauseType.AUTO, 1_760_000_000_000L, 45L, 2_500.0))
        val stats = WorkoutPauseStatisticsCalculator.calculate(single, totalElapsedTimeSec = 900L)

        assertNotNull(stats)
        requireNotNull(stats)
        assertEquals(1, stats.totalCount)
        assertEquals(1, stats.autoCount)
        assertEquals(0, stats.manualCount)
        assertEquals(0, stats.unknownCount)
        assertTrue(stats.hasExplicitTypes)
        assertEquals(45L, stats.totalPausedSec)
        assertEquals(5.0, stats.pausedTimePercent!!, 0.001)
        assertEquals(45L, stats.minDurationSec)
        assertEquals(45.0, stats.medianDurationSec, 0.001)
        assertEquals(45.0, stats.meanDurationSec, 0.001)
        assertEquals(45L, stats.maxDurationSec)
        assertEquals(45L, stats.medianDurationRoundedSec)
        assertEquals(45L, stats.meanDurationRoundedSec)
    }

    @Test
    @Tst("TST-WKO-043.1")
    fun testCalculate_oddAndEvenCountMedians_andChronologicalSort_TST_WKO_043_1() {
        val t0 = 1_760_000_000_000L
        // Deliberately unsorted start times to verify numeric chronological ordering
        val evenPauses = listOf(
            pause(4L, WorkoutPauseType.MANUAL, t0 + 400_000L, 120L),
            pause(1L, WorkoutPauseType.AUTO, t0 + 100_000L, 10L),
            pause(3L, WorkoutPauseType.AUTO, t0 + 300_000L, 45L),
            pause(2L, WorkoutPauseType.MANUAL, t0 + 200_000L, 20L)
        )
        val evenStats = WorkoutPauseStatisticsCalculator.calculate(evenPauses, totalElapsedTimeSec = 1_000L)!!
        assertEquals(listOf(1L, 2L, 3L, 4L), evenStats.chronologicalPauses.map { it.id })
        // Sorted durations: [10, 20, 45, 120] -> median = (20 + 45) / 2.0 = 32.5, mean = 195 / 4 = 48.75
        assertEquals(10L, evenStats.minDurationSec)
        assertEquals(32.5, evenStats.medianDurationSec, 0.001)
        assertEquals(33L, evenStats.medianDurationRoundedSec)
        assertEquals(48.75, evenStats.meanDurationSec, 0.001)
        assertEquals(49L, evenStats.meanDurationRoundedSec)
        assertEquals(120L, evenStats.maxDurationSec)
        assertEquals(2, evenStats.autoCount)
        assertEquals(2, evenStats.manualCount)

        // Odd count: add a 5th pause of 300s -> sorted [10, 20, 45, 120, 300] -> median = 45.0
        val oddPauses = evenPauses + pause(5L, WorkoutPauseType.AUTO, t0 + 500_000L, 300L)
        val oddStats = WorkoutPauseStatisticsCalculator.calculate(oddPauses, totalElapsedTimeSec = 2_000L)!!
        assertEquals(45.0, oddStats.medianDurationSec, 0.001)
        assertEquals(99.0, oddStats.meanDurationSec, 0.001)
        assertEquals(300L, oddStats.maxDurationSec)
    }

    @Test
    @Tst("TST-WKO-043.1")
    fun testCalculate_elapsedPercentFallbacksAndClamping_TST_WKO_043_1() {
        val pauses = listOf(pause(1L, WorkoutPauseType.UNKNOWN, 1_760_000_000_000L, 300L))

        // Fallback to activeTimeSec + totalPausedSec when totalElapsedTimeSec <= 0
        val activeFallback = WorkoutPauseStatisticsCalculator.calculate(
            pauses = pauses,
            totalElapsedTimeSec = 0L,
            activeTimeSec = 900L
        )!!
        assertEquals(25.0, activeFallback.pausedTimePercent!!, 0.001)
        assertFalse(activeFallback.hasExplicitTypes)

        // Null percent when both elapsed and active are non-positive
        val noElapsed = WorkoutPauseStatisticsCalculator.calculate(
            pauses = pauses,
            totalElapsedTimeSec = 0L,
            activeTimeSec = 0L
        )!!
        assertNull(noElapsed.pausedTimePercent)

        // Clamped to 100.0% when paused time exceeds recorded elapsed time due to rounding
        val clamped = WorkoutPauseStatisticsCalculator.calculate(
            pauses = pauses,
            totalElapsedTimeSec = 200L
        )!!
        assertEquals(100.0, clamped.pausedTimePercent!!, 0.001)
    }

    @Test
    @Tst("TST-WKO-043.1")
    fun testQuasiLogBucketBoundaries_allSevenBucketsExact_TST_WKO_043_1() {
        assertEquals(PauseDurationBucket.UNDER_15S, PauseDurationBucket.fromDurationSec(-5L))
        assertEquals(PauseDurationBucket.UNDER_15S, PauseDurationBucket.fromDurationSec(0L))
        assertEquals(PauseDurationBucket.UNDER_15S, PauseDurationBucket.fromDurationSec(14L))
        assertEquals(PauseDurationBucket.S15_TO_30, PauseDurationBucket.fromDurationSec(15L))
        assertEquals(PauseDurationBucket.S15_TO_30, PauseDurationBucket.fromDurationSec(29L))
        assertEquals(PauseDurationBucket.S30_TO_60, PauseDurationBucket.fromDurationSec(30L))
        assertEquals(PauseDurationBucket.S30_TO_60, PauseDurationBucket.fromDurationSec(59L))
        assertEquals(PauseDurationBucket.M1_TO_2, PauseDurationBucket.fromDurationSec(60L))
        assertEquals(PauseDurationBucket.M1_TO_2, PauseDurationBucket.fromDurationSec(119L))
        assertEquals(PauseDurationBucket.M2_TO_5, PauseDurationBucket.fromDurationSec(120L))
        assertEquals(PauseDurationBucket.M2_TO_5, PauseDurationBucket.fromDurationSec(299L))
        assertEquals(PauseDurationBucket.M5_TO_15, PauseDurationBucket.fromDurationSec(300L))
        assertEquals(PauseDurationBucket.M5_TO_15, PauseDurationBucket.fromDurationSec(899L))
        assertEquals(PauseDurationBucket.OVER_15M, PauseDurationBucket.fromDurationSec(900L))
        assertEquals(PauseDurationBucket.OVER_15M, PauseDurationBucket.fromDurationSec(1_200L))
    }

    @Test
    @Tst("TST-WKO-043.1")
    fun testBucketAggregation_shortTrafficLightsAndLongErrandSeparateCleanly_TST_WKO_043_1() {
        val t0 = 1_760_000_000_000L
        val pauses = listOf(
            pause(1L, WorkoutPauseType.AUTO, t0 + 10_000L, 18L),
            pause(2L, WorkoutPauseType.AUTO, t0 + 50_000L, 22L),
            pause(3L, WorkoutPauseType.MANUAL, t0 + 90_000L, 25L),
            pause(4L, WorkoutPauseType.MANUAL, t0 + 300_000L, 1_200L) // 20m stop
        )
        val stats = WorkoutPauseStatisticsCalculator.calculate(pauses, totalElapsedTimeSec = 3_600L)!!

        assertEquals(7, stats.buckets.size)
        val s15To30 = stats.buckets.first { it.bucket == PauseDurationBucket.S15_TO_30 }
        assertEquals(3, s15To30.count)
        assertEquals(2, s15To30.autoCount)
        assertEquals(1, s15To30.manualCount)
        assertEquals(65L, s15To30.totalDurationSec)
        assertEquals(40L, s15To30.autoDurationSec)
        assertEquals(25L, s15To30.manualDurationSec)

        val over15m = stats.buckets.first { it.bucket == PauseDurationBucket.OVER_15M }
        assertEquals(1, over15m.count)
        assertEquals(0, over15m.autoCount)
        assertEquals(1, over15m.manualCount)
        assertEquals(1_200L, over15m.totalDurationSec)

        assertEquals(3, stats.maxBucketCount)
        assertEquals(1_200L, stats.maxBucketDurationSec)
    }
}
