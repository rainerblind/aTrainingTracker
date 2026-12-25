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

package com.atrainingtracker.trainingtracker.physiology

import com.atrainingtracker.trainingtracker.testing.Tst

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Pure-JVM verification suite for [MmpDensityCalculator] and [MmpDensityGrid]
 * (`TST-REV-024.1`, `REQ-REV-024.1`, `ATT-9819`).
 */
class MmpDensityCalculatorTest {

    @Test
    @Tst("TST-REV-024.1")
    fun steadyRide_producesExactMaxMedianAndSingleTightPeakBand() {
        // 30-minute steady ride at constant 220 W
        val samples = List<Double?>(1800) { 220.0 }
        val grid = MmpDensityCalculator.computeSingleWorkoutDensity(samples)

        assertTrue(grid.isAvailable)
        assertTrue(grid.durationsSec.containsAll(listOf(5, 60, 300, 1200)))
        assertEquals(5, grid.minDurationSec)
        assertEquals(1800, grid.maxDurationSec)
        assertEquals(MmpDensityCalculator.DEFAULT_POWER_BIN_COUNT, grid.binCount)

        for (colIdx in grid.durationsSec.indices) {
            assertEquals(220.0, grid.maxWatts[colIdx], 1e-6)
            assertEquals(220.0, grid.medianWatts[colIdx], 1e-6)

            val col = grid.normalizedIntensity[colIdx]
            assertEquals(1.0f, col.maxOrNull() ?: 0f, 1e-5f)
            // Peak intensity bin must lie directly at 220 W
            val peakBin = col.indices.maxByOrNull { col[it] }!!
            val binLow = grid.powerBinEdgesW[peakBin]
            val binHigh = grid.powerBinEdgesW[peakBin + 1]
            assertTrue(
                "Peak bin [$binLow, $binHigh] must contain 220 W",
                220.0 in (binLow - 1e-6)..(binHigh + 1e-6)
            )
            // Intensity far away from 220 W (e.g. 50 W) must be 0
            assertEquals(0f, grid.sampleIntensity(grid.durationsSec[colIdx].toDouble(), 50.0), 1e-5f)
        }
    }

    @Test
    @Tst("TST-REV-024.1")
    fun bimodalIntervalWorkout_detectsTwoDistinctClustersAt5mBeneathMaxEnvelope() {
        // Criterion 1: 4×5 min intervals (320 W) alternating with 5 min recoveries (150 W) = 40 min (2400 s)
        val samples = ArrayList<Double?>(2400)
        repeat(4) {
            repeat(300) { samples.add(320.0) }
            repeat(300) { samples.add(150.0) }
        }

        val grid = MmpDensityCalculator.computeSingleWorkoutDensity(samples)
        assertTrue(grid.isAvailable)

        val idx5m = grid.durationsSec.indexOf(300)
        assertTrue("5m (300s) anchor must be present", idx5m >= 0)
        assertEquals(320.0, grid.maxWatts[idx5m], 0.5)
        // Exact median of symmetric alternating 320 W / 150 W 5m rolling windows is 235 W
        assertEquals(235.0, grid.medianWatts[idx5m], 5.0)

        // Compare vertical density at 150 W cluster, 235 W transition valley, and 320 W cluster
        // Note: on 4×5m exact square waves, 5m rolling averages spend 1 second at pure 320 W and 1 second
        // at pure 150 W per transition, while steady plateaus occur whenever blocks exceed 5m;
        // verify with 6-min blocks (360s) so 5m windows dwell clearly on BOTH 150 W and 320 W clusters!
        val dwellSamples = ArrayList<Double?>(2880)
        repeat(4) {
            repeat(360) { dwellSamples.add(320.0) }
            repeat(360) { dwellSamples.add(150.0) }
        }
        val dwellGrid = MmpDensityCalculator.computeSingleWorkoutDensity(dwellSamples)
        val dwellIdx5m = dwellGrid.durationsSec.indexOf(300)
        assertTrue(dwellIdx5m >= 0)
        assertEquals(320.0, dwellGrid.maxWatts[dwellIdx5m], 0.5)

        val intensityAt150 = dwellGrid.sampleIntensity(300.0, 150.0)
        val intensityAt235 = dwellGrid.sampleIntensity(300.0, 235.0)
        val intensityAt320 = dwellGrid.sampleIntensity(300.0, 320.0)
        assertTrue("150 W recovery cluster must be bright (was $intensityAt150)", intensityAt150 >= 0.70f)
        assertTrue("320 W interval cluster must be bright (was $intensityAt320)", intensityAt320 >= 0.70f)
        assertTrue(
            "Mid-valley at 235 W ($intensityAt235) must be dimmer than both 150 W ($intensityAt150) and 320 W ($intensityAt320) clusters",
            intensityAt235 < intensityAt150 * 0.65f && intensityAt235 < intensityAt320 * 0.65f
        )

        // Strictly zero density above the max envelope
        assertEquals(0f, dwellGrid.sampleIntensity(300.0, 345.0), 1e-5f)
    }

    @Test
    @Tst("TST-REV-024.1")
    fun coastingExclusion_normalizesPedalingClusterToPeakBrightnessDespite35PctZeroWatts() {
        // Criterion 2: 35% of 5s rolling windows are 0 W (coasting), 65% pedaling around 220 W
        val samples = ArrayList<Double?>(1000)
        repeat(360) { samples.add(0.0) }
        repeat(640) { idx -> samples.add(218.0 + (idx % 5)) } // tight 218..222 W cluster

        val grid = MmpDensityCalculator.computeSingleWorkoutDensity(samples)
        assertTrue(grid.isAvailable)
        val idx5s = grid.durationsSec.indexOf(5)
        assertEquals(0, idx5s)

        val col5s = grid.normalizedIntensity[idx5s]
        val peakBin = col5s.indices.maxByOrNull { col5s[it] }!!
        val peakCenterW = 0.5 * (grid.powerBinEdgesW[peakBin] + grid.powerBinEdgesW[peakBin + 1])

        // 220 W pedaling cluster MUST normalize to 1.0f peak brightness (not dimmed by 0 W coasting)
        assertEquals(1.0f, col5s[peakBin], 1e-5f)
        assertTrue("Modal peak ($peakCenterW W) must lie at ~220 W, not 0 W", abs(peakCenterW - 220.0) < 12.0)
        // 0 W bin must remain completely dark (coasting excluded)
        assertTrue("Lowest 0 W bin must not dominate (was ${col5s[0]})", col5s[0] < 0.05f)
        // P50 median reflects active pedaling around 220 W
        assertEquals(220.0, grid.medianWatts[idx5s], 5.0)
    }

    @Test
    @Tst("TST-REV-024.1")
    fun prefixSumRollingMaxAndMedian_matchNaiveBruteForceExactly() {
        val samples = List<Double?>(400) { i ->
            when {
                i in 50..54 -> 620.0
                i in 120..179 -> 340.0
                i in 240..259 -> 0.0
                else -> 190.0 + (i % 17) * 3.0
            }
        }
        val grid = MmpDensityCalculator.computeSingleWorkoutDensity(samples)
        assertTrue(grid.isAvailable)

        for (anchor in listOf(5, 60, 300)) {
            val idx = grid.durationsSec.indexOf(anchor)
            assertTrue("Anchor $anchor must exist", idx >= 0)
            // Brute-force naive rolling windows
            val positiveMeans = ArrayList<Double>()
            for (start in 0..(samples.size - anchor)) {
                var sum = 0.0
                var hasPos = false
                for (k in start until start + anchor) {
                    val v = samples[k] ?: 0.0
                    sum += v
                    if (v > 0.0) hasPos = true
                }
                if (hasPos) {
                    positiveMeans.add(sum / anchor.toDouble())
                }
            }
            positiveMeans.sort()
            val expectedMax = positiveMeans.last()
            val m = positiveMeans.size
            val expectedMedian = if (m % 2 == 1) positiveMeans[m / 2] else 0.5 * (positiveMeans[m / 2 - 1] + positiveMeans[m / 2])

            assertEquals("Max mismatch at ${anchor}s", expectedMax, grid.maxWatts[idx], 1e-6)
            assertEquals("Median mismatch at ${anchor}s", expectedMedian, grid.medianWatts[idx], 1e-6)
            assertEquals("Sample count mismatch at ${anchor}s", m, grid.sampleCounts[idx])
        }
    }

    @Test
    @Tst("TST-REV-024.1")
    fun edgeCases_emptyShortZeroNullAndSpikesReturnUnavailableSafely() {
        assertFalse(MmpDensityCalculator.computeSingleWorkoutDensity(emptyList()).isAvailable)
        assertFalse(MmpDensityCalculator.computeSingleWorkoutDensity(listOf(250.0, 260.0, 270.0, 280.0)).isAvailable)
        assertFalse(MmpDensityCalculator.computeSingleWorkoutDensity(List(60) { 0.0 }).isAvailable)
        assertFalse(MmpDensityCalculator.computeSingleWorkoutDensity(List(60) { null }).isAvailable)
        assertFalse(MmpDensityCalculator.computeSingleWorkoutDensity(List(60) { 3200.0 }).isAvailable)

        // Timestamp gap > 15s splits into two 10s segments -> max duration must be 10s (not 20s)
        val splitPowers = List<Double?>(20) { 250.0 }
        val splitTimestamps = List<Long?>(20) { i -> if (i < 10) 1000L + i else 1100L + (i - 10) }
        val splitGrid = MmpDensityCalculator.computeSingleWorkoutDensity(splitPowers, splitTimestamps)
        assertTrue(splitGrid.isAvailable)
        assertEquals(10, splitGrid.maxDurationSec)
    }

    @Test
    @Tst("TST-REV-024.1")
    fun sharedLongitudinalKdeHelper_enforcesMinSamplesAndFindsModalCluster() {
        // Ready for ATT-9821: 10 workouts clustering around 240 W at 5m + 1 race peak at 340 W
        val samples5m = listOf(235.0, 238.0, 240.0, 241.0, 242.0, 239.0, 244.0, 236.0, 243.0, 240.0, 340.0)
        val samples20m = listOf(210.0, 215.0) // < 3 workouts -> gated out

        val grid = MmpDensityCalculator.computeGridFromDurationSamples(
            samplesByDurationSec = mapOf(
                300 to samples5m,
                1200 to samples20m
            ),
            minSamplesPerColumn = 3
        )

        assertTrue(grid.isAvailable)
        assertEquals(listOf(300), grid.durationsSec)
        assertEquals(340.0, grid.maxWatts[0], 1e-6)
        // Sorted 11 values: [235, 236, 238, 239, 240, 240, 241, 242, 243, 244, 340] -> index 5 = 240.0
        assertEquals(240.0, grid.medianWatts[0], 1e-6)
        assertEquals(11, grid.sampleCounts[0])

        val peakAt240 = grid.sampleIntensity(300.0, 240.0)
        val intensityAt340 = grid.sampleIntensity(300.0, 340.0)
        assertTrue("Modal cluster at 240 W must be near 1.0f (was $peakAt240)", peakAt240 >= 0.90f)
        assertTrue("Isolated 340 W outlier ($intensityAt340) must be far dimmer than 240 W cluster ($peakAt240)", intensityAt340 < 0.30f)

        // All columns < 3 -> unavailable
        val sparseGrid = MmpDensityCalculator.computeGridFromDurationSamples(
            samplesByDurationSec = mapOf(5 to listOf(700.0, 720.0)),
            minSamplesPerColumn = 3
        )
        assertFalse(sparseGrid.isAvailable)
    }

    @Test
    @Tst("TST-REV-024.1")
    fun lookupAtDuration_interpolatesSmoothlyAndClampsOutOfBounds() {
        val samples = List<Double?>(600) { i -> if (i in 10..14) 500.0 else 200.0 }
        val grid = MmpDensityCalculator.computeSingleWorkoutDensity(samples)
        assertTrue(grid.isAvailable)

        val at5s = grid.lookupAtDuration(5.0)
        assertNotNull(at5s)
        assertEquals(5, at5s!!.durationSeconds)
        assertEquals(500.0, at5s.maxWatts, 1e-6)

        val at1m = grid.lookupAtDuration(60.0)
        assertNotNull(at1m)
        assertEquals(60, at1m!!.durationSeconds)
        assertTrue(at1m.maxWatts in 220.0..230.0)
        assertEquals(200.0, at1m.medianWatts!!, 2.0)

        // Clamping below min and above max
        assertEquals(5, grid.lookupAtDuration(1.0)!!.durationSeconds)
        assertEquals(600, grid.lookupAtDuration(9999.0)!!.durationSeconds)
    }

    @Test
    @Tst("TST-REV-024.1")
    fun lookupAtDuration_snapZoneWithin3PercentLogDistanceReturnsExactAnchorValues_TST_SET_140_2() {
        val grid = MmpDensityCalculator.computeGridFromDurationSamples(
            samplesByDurationSec = mapOf(
                5 to listOf(520.0, 560.0, 892.0),
                60 to listOf(320.0, 340.0, 355.0, 410.0, 485.0),
                300 to listOf(230.0, 236.0, 240.0, 244.0, 250.0, 270.0, 352.0)
            ),
            minSamplesPerColumn = 3
        )
        assertTrue(grid.isAvailable)

        // Upper snap zone (t = 0.985 between 5s and 60s) -> must return exact 60s anchor metrics
        val near1mFromLeft = 5.0 * Math.pow(60.0 / 5.0, 0.985)
        val leftSnap = requireNotNull(grid.lookupAtDuration(near1mFromLeft))
        assertEquals(60, leftSnap.durationSeconds)
        assertEquals(485.0, leftSnap.maxWatts, 1e-6)
        assertEquals(355.0, requireNotNull(leftSnap.medianWatts), 1e-6)
        assertEquals(5, leftSnap.sampleCount)

        // Lower snap zone (t = 0.02 between 60s and 300s) -> must return exact 60s anchor metrics
        val near1mFromRight = 60.0 * Math.pow(300.0 / 60.0, 0.02)
        val rightSnap = requireNotNull(grid.lookupAtDuration(near1mFromRight))
        assertEquals(60, rightSnap.durationSeconds)
        assertEquals(485.0, rightSnap.maxWatts, 1e-6)
        assertEquals(355.0, requireNotNull(rightSnap.medianWatts), 1e-6)
        assertEquals(5, rightSnap.sampleCount)

        // Upper snap zone (t = 0.98 between 60s and 300s) -> must return exact 300s anchor metrics
        val near5mFromLeft = 60.0 * Math.pow(300.0 / 60.0, 0.98)
        val snap5m = requireNotNull(grid.lookupAtDuration(near5mFromLeft))
        assertEquals(300, snap5m.durationSeconds)
        assertEquals(352.0, snap5m.maxWatts, 1e-6)
        assertEquals(244.0, requireNotNull(snap5m.medianWatts), 1e-6)
        assertEquals(7, snap5m.sampleCount)
    }

    @Test
    @Tst("TST-REV-024.1")
    fun performanceBenchmark_threeHourRideCompletesWellUnder50ms() {
        // 3-hour ride = 10,800 1-Hz samples with mixed intervals and descents
        val samples = List<Double?>(10_800) { i ->
            when {
                i % 600 < 300 -> 285.0 + (i % 25)
                i % 600 in 300..360 -> 0.0
                else -> 175.0 + (i % 15)
            }
        }
        // Warm up JIT once
        val warmup = MmpDensityCalculator.computeSingleWorkoutDensity(samples)
        assertTrue(warmup.isAvailable)
        assertEquals(3600, warmup.maxDurationSec)
        assertTrue(warmup.durationsSec.size in 20..26)

        // Measure median across 3 runs
        val timingsMs = LongArray(3)
        for (run in 0 until 3) {
            val startNs = System.nanoTime()
            val grid = MmpDensityCalculator.computeSingleWorkoutDensity(samples)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            assertTrue(grid.isAvailable)
            timingsMs[run] = elapsedMs
        }
        timingsMs.sort()
        val medianMs = timingsMs[1]
        assertTrue(
            "Expected 10,800-sample density computation < 50 ms, but median was ${medianMs}ms (runs=${timingsMs.toList()})",
            medianMs < 50L
        )
    }
}
