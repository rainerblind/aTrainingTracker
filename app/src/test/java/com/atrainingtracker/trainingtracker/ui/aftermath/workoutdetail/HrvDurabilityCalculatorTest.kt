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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [HrvDurabilityCalculator] and [formatRunningPaceReference] verifying
 * REQ-PER-038 and TST-PER-046 (ATT-4970, ATT-10309).
 */
class HrvDurabilityCalculatorTest {

    private val dummyLatLng = LatLng(48.0, 11.0)

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
    }

    private fun createPoint(
        timeSec: Long,
        power: Int? = 200,
        speedMps: Double? = 8.0,
        alpha1: Double? = 0.85,
        artifactRate: Double? = 1.0
    ): PathPoint = PathPoint(
        distance = 0.0,
        latLng = dummyLatLng,
        altitude = 500.0,
        timeSec = timeSec,
        hr = 140,
        power = power,
        speedMps = speedMps,
        hrvDfaA1 = alpha1,
        hrvArtifactRate = artifactRate
    )

    @Test
    @Tst("TST-PER-046.1")
    fun testEmptyOrNonHrvPointsReturnNoHrvData() {
        val resultEmpty = HrvDurabilityCalculator.calculateDurability(emptyList())
        assertEquals(HrvDurabilityStatus.NO_HRV_DATA, resultEmpty.status)
        assertEquals(HrvDurabilityRegime.NONE, resultEmpty.regime)
        assertNull(resultEmpty.durabilityDriftPct)

        val nonHrvPoints = (0 until 100).map { i ->
            createPoint(timeSec = i * 5L, alpha1 = null, artifactRate = null)
        }
        val resultNonHrv = HrvDurabilityCalculator.calculateDurability(nonHrvPoints)
        assertEquals(HrvDurabilityStatus.NO_HRV_DATA, resultNonHrv.status)
        assertEquals(HrvDurabilityRegime.NONE, resultNonHrv.regime)
        assertNull(resultNonHrv.durabilityDriftPct)
    }

    @Test
    @Tst("TST-PER-046.1")
    fun testShortWorkoutsUnder40MinYieldInsufficientDuration() {
        // 35-minute workout (2100 s) and 39m55s boundary (2395 s) must be suppressed
        for (durationSec in listOf(2100, 2395)) {
            val points = (0..durationSec step 5).map { t ->
                createPoint(timeSec = t.toLong(), power = 200, alpha1 = 0.85)
            }
            val result = HrvDurabilityCalculator.calculateDurability(points)
            assertEquals("Duration ${durationSec}s must yield INSUFFICIENT_DURATION", HrvDurabilityStatus.INSUFFICIENT_DURATION, result.status)
            assertEquals(HrvDurabilityRegime.NONE, result.regime)
            assertNull(result.freshBaselineMean)
            assertNull(result.lateMean)
            assertNull(result.durabilityDriftPct)
        }
    }

    @Test
    @Tst("TST-PER-046.1")
    fun testExact40MinBoundaryUsesNonOverlappingMediumWindows() {
        // 40-minute workout (2400 s):
        // Warmup 0..595s: alpha1 = 1.20 (must be excluded)
        // Fresh 10–25m (600..1500s): alpha1 = 0.80 (includes exact boundary t=1500)
        // Late 25–40m ((1500, 2400]): alpha1 = 0.72 (-10% drift, strictly non-overlapping with t=1500)
        val points = (0..2400 step 5).map { t ->
            val a1 = when {
                t < 600 -> 1.20
                t <= 1500 -> 0.80
                else -> 0.72
            }
            createPoint(timeSec = t.toLong(), power = null, speedMps = 3.333, alpha1 = a1)
        }

        val result = HrvDurabilityCalculator.calculateDurability(points)
        assertEquals(HrvDurabilityStatus.VALID, result.status)
        assertEquals(HrvDurabilityRegime.MEDIUM_ENDURANCE, result.regime)
        assertEquals(10, result.freshWindowStartMin)
        assertEquals(25, result.freshWindowEndMin)
        assertEquals(25, result.lateWindowStartMin)
        assertEquals(40, result.lateWindowEndMin)
        assertFalse(result.isPowerBased)
        assertEquals(0.80, result.freshBaselineMean!!, 0.001)
        assertEquals(0.72, result.lateMean!!, 0.001)
        assertEquals(-10.0, result.durabilityDriftPct!!, 0.01)
    }

    @Test
    @Tst("TST-PER-046.1")
    fun testMediumEndurance61MinRunMatchesAdaptiveWindowsAndSlices() {
        // Mirrors 61-minute steady Polar H10 run (3660 s):
        // Warmup 0–10m (0..595s): excluded from fresh window
        // Fresh 10–25m (600..1500s): alpha1 = 0.85, speed = 3.333 m/s (5:00 min/km)
        // Mid 25–46m (1505..2760s): alpha1 = 0.78
        // Late 46–61m (2765..3660s): alpha1 = 0.7225 (-15.0% drift)
        val points = (0..3660 step 5).map { t ->
            val a1 = when {
                t < 600 -> 1.10
                t <= 1500 -> 0.85
                t <= 2760 -> 0.78
                else -> 0.7225
            }
            createPoint(timeSec = t.toLong(), power = null, speedMps = 3.333, alpha1 = a1)
        }

        val result = HrvDurabilityCalculator.calculateDurability(points)
        assertEquals(HrvDurabilityStatus.VALID, result.status)
        assertEquals(HrvDurabilityRegime.MEDIUM_ENDURANCE, result.regime)
        assertEquals(10, result.freshWindowStartMin)
        assertEquals(25, result.freshWindowEndMin)
        assertEquals(46, result.lateWindowStartMin)
        assertEquals(61, result.lateWindowEndMin)
        assertFalse(result.isPowerBased)
        assertEquals(3.333, result.referenceIntensity!!, 0.001)
        assertEquals(0.85, result.freshBaselineMean!!, 0.001)
        assertEquals(0.7225, result.lateMean!!, 0.001)
        assertEquals(-15.0, result.durabilityDriftPct!!, 0.01)

        // Slices start at 0–15m for Medium Endurance regime
        assertTrue(result.slices.size >= 4)
        assertEquals(0, result.slices[0].startMinute)
        assertEquals(15, result.slices[0].endMinute)
        assertEquals(15, result.slices[1].startMinute)
        assertEquals(30, result.slices[1].endMinute)
        assertEquals(30, result.slices[2].startMinute)
        assertEquals(45, result.slices[2].endMinute)
        assertEquals(45, result.slices[3].startMinute)
        assertEquals(60, result.slices[3].endMinute)
    }

    @Test
    @Tst("TST-PER-046.1")
    fun testMediumToLongRegimeBoundary69m55sVs70m() {
        // 69m55s (4195 s) -> MEDIUM_ENDURANCE (10–25m vs 54–69m)
        val mediumPoints = (0..4195 step 5).map { t ->
            createPoint(timeSec = t.toLong(), power = 200, alpha1 = if (t > 3295) 0.72 else 0.80)
        }
        val mediumResult = HrvDurabilityCalculator.calculateDurability(mediumPoints)
        assertEquals(HrvDurabilityStatus.VALID, mediumResult.status)
        assertEquals(HrvDurabilityRegime.MEDIUM_ENDURANCE, mediumResult.regime)
        assertEquals(10, mediumResult.freshWindowStartMin)
        assertEquals(25, mediumResult.freshWindowEndMin)
        assertEquals(54, mediumResult.lateWindowStartMin)
        assertEquals(69, mediumResult.lateWindowEndMin)

        // Exact 70 min (4200 s) -> LONG_ENDURANCE (15–45m vs >60m, >= 10 min late matched)
        val longPoints = (0..4200 step 5).map { t ->
            createPoint(timeSec = t.toLong(), power = 200, alpha1 = if (t > 3600) 0.68 else 0.80)
        }
        val longResult = HrvDurabilityCalculator.calculateDurability(longPoints)
        assertEquals(HrvDurabilityStatus.VALID, longResult.status)
        assertEquals(HrvDurabilityRegime.LONG_ENDURANCE, longResult.regime)
        assertEquals(15, longResult.freshWindowStartMin)
        assertEquals(45, longResult.freshWindowEndMin)
        assertEquals(60, longResult.lateWindowStartMin)
        assertNull(longResult.lateWindowEndMin)
        assertEquals(-15.0, longResult.durabilityDriftPct!!, 0.01)
    }

    @Test
    @Tst("TST-PER-046.1")
    fun testFreshBaselineAndLateSegmentWindowSelectionAndDrift() {
        // 90-minute workout (5400 s) -> preserved Long Endurance behavior
        // Fresh baseline (15–45 min): alpha1 = 0.80, power = 200W
        // Late segment (>60 min / 3600–5400 s): alpha1 = 0.64 (-20%), power = 200W
        val points = (0..5400 step 5).map { t ->
            val a1 = if (t > 3600) 0.64 else 0.80
            createPoint(timeSec = t.toLong(), power = 200, alpha1 = a1)
        }

        val result = HrvDurabilityCalculator.calculateDurability(points)
        assertEquals(HrvDurabilityStatus.VALID, result.status)
        assertEquals(HrvDurabilityRegime.LONG_ENDURANCE, result.regime)
        assertEquals(15, result.freshWindowStartMin)
        assertEquals(45, result.freshWindowEndMin)
        assertEquals(60, result.lateWindowStartMin)
        assertNull(result.lateWindowEndMin)
        assertNotNull(result.freshBaselineMean)
        assertNotNull(result.lateMean)
        assertNotNull(result.durabilityDriftPct)

        assertEquals(0.80, result.freshBaselineMean!!, 0.001)
        assertEquals(0.64, result.lateMean!!, 0.001)
        assertEquals(-20.0, result.durabilityDriftPct!!, 0.01)
        assertEquals(200.0, result.referenceIntensity!!, 0.001)
        assertTrue(result.isPowerBased)
    }

    @Test
    @Tst("TST-PER-046.2")
    fun testIsoIntensityBandFilteringAndNormalization() {
        val points = mutableListOf<PathPoint>()
        // Warmup (0–15 min)
        for (t in 0 until 900 step 5) {
            points.add(createPoint(timeSec = t.toLong(), power = 150, alpha1 = 0.90))
        }
        // Fresh baseline (15–45 min): alternating 190 W, 200 W, 210 W -> median 200 W
        for (t in 900..2700 step 5) {
            val p = when ((t / 5) % 3) {
                0 -> 190
                1 -> 200
                else -> 210
            }
            val a1 = 0.80 * (200.0 / p)
            points.add(createPoint(timeSec = t.toLong(), power = p, alpha1 = a1))
        }
        // Transition (45–60 min)
        for (t in 2705..3600 step 5) {
            points.add(createPoint(timeSec = t.toLong(), power = 250, alpha1 = 0.70))
        }
        // Late segment (60–90 min): alternating 190 W, 200 W, 210 W with drift (-10%)
        for (t in 3605..5400 step 5) {
            val p = when ((t / 5) % 3) {
                0 -> 190
                1 -> 200
                else -> 210
            }
            val a1 = 0.72 * (200.0 / p)
            points.add(createPoint(timeSec = t.toLong(), power = p, alpha1 = a1))
        }

        val result = HrvDurabilityCalculator.calculateDurability(points)
        assertEquals(HrvDurabilityStatus.VALID, result.status)
        assertEquals(200.0, result.referenceIntensity!!, 0.001)
        assertEquals(0.80, result.freshBaselineMean!!, 0.01)
        assertEquals(0.72, result.lateMean!!, 0.01)
        assertEquals(-10.0, result.durabilityDriftPct!!, 0.05)
    }

    @Test
    @Tst("TST-PER-046.3")
    fun testArtifactRateGatingExcludesNoisySamplesInBothRegimes() {
        // Long regime: late segment artifact rate > 5.0%
        val longPoints = (0..5400 step 5).map { t ->
            val art = if (t > 3600) 8.0 else 1.0
            createPoint(timeSec = t.toLong(), power = 200, alpha1 = 0.80, artifactRate = art)
        }
        val longResult = HrvDurabilityCalculator.calculateDurability(longPoints)
        assertEquals(HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA, longResult.status)
        assertNull(longResult.durabilityDriftPct)

        // Medium regime (50 min / 3000 s): late segment (35–50m) artifact rate > 5.0%
        val mediumPoints = (0..3000 step 5).map { t ->
            val art = if (t > 2100) 6.5 else 1.0
            createPoint(timeSec = t.toLong(), power = null, speedMps = 3.2, alpha1 = 0.80, artifactRate = art)
        }
        val mediumResult = HrvDurabilityCalculator.calculateDurability(mediumPoints)
        assertEquals(HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA, mediumResult.status)
        assertNull(mediumResult.durabilityDriftPct)
    }

    @Test
    @Tst("TST-PER-046.3")
    fun testInsufficientMatchedDataGuardsForLong10MinAndMedium5Min() {
        // Long regime (90 min): late segment has only 300 s matched (< 600 s minimum)
        val longPoints = (0..5400 step 5).map { t ->
            val p = if (t in 3605..3900) 200 else if (t > 3900) 350 else 200
            createPoint(timeSec = t.toLong(), power = p, alpha1 = 0.80)
        }
        val longResult = HrvDurabilityCalculator.calculateDurability(longPoints)
        assertEquals(HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA, longResult.status)
        assertNull(longResult.durabilityDriftPct)

        // Medium regime (50 min / 3000 s, late 2105..3000): only 250 s matched (< 300 s minimum)
        val mediumInsufficient = (0..3000 step 5).map { t ->
            val speed = if (t in 2105..2350) 3.0 else if (t > 2350) 5.0 else 3.0
            createPoint(timeSec = t.toLong(), power = null, speedMps = speed, alpha1 = 0.80)
        }
        val mediumFailResult = HrvDurabilityCalculator.calculateDurability(mediumInsufficient)
        assertEquals(HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA, mediumFailResult.status)
        assertNull(mediumFailResult.durabilityDriftPct)

        // Medium regime (50 min / 3000 s): exact 300 s matched in late window (60 samples * 5s) -> VALID
        val mediumExactMin = (0..3000 step 5).map { t ->
            val speed = if (t in 2105..2400) 3.0 else if (t > 2400) 5.0 else 3.0
            createPoint(timeSec = t.toLong(), power = null, speedMps = speed, alpha1 = if (t > 2100) 0.74 else 0.80)
        }
        val mediumPassResult = HrvDurabilityCalculator.calculateDurability(mediumExactMin)
        assertEquals(HrvDurabilityStatus.VALID, mediumPassResult.status)
        assertEquals(HrvDurabilityRegime.MEDIUM_ENDURANCE, mediumPassResult.regime)
        assertEquals(300L, mediumPassResult.lateMatchedSeconds)
    }

    @Test
    @Tst("TST-PER-046.3")
    fun testDriftClassificationBoundaries() {
        assertEquals(HrvDurabilityDriftClass.STABLE, HrvDurabilityCalculator.classifyDrift(4.0))
        assertEquals(HrvDurabilityDriftClass.STABLE, HrvDurabilityCalculator.classifyDrift(0.0))
        assertEquals(HrvDurabilityDriftClass.STABLE, HrvDurabilityCalculator.classifyDrift(-9.9))
        assertEquals(HrvDurabilityDriftClass.MODERATE_DRIFT, HrvDurabilityCalculator.classifyDrift(-10.0))
        assertEquals(HrvDurabilityDriftClass.MODERATE_DRIFT, HrvDurabilityCalculator.classifyDrift(-15.0))
        assertEquals(HrvDurabilityDriftClass.MODERATE_DRIFT, HrvDurabilityCalculator.classifyDrift(-20.0))
        assertEquals(HrvDurabilityDriftClass.HIGH_DRIFT, HrvDurabilityCalculator.classifyDrift(-20.1))
        assertEquals(HrvDurabilityDriftClass.HIGH_DRIFT, HrvDurabilityCalculator.classifyDrift(-30.0))
    }

    @Test
    @Tst("TST-PER-046.4")
    fun testSliceTrajectoryGenerationForLongWorkoutsPreserved() {
        // 120-minute workout (7200 s) -> preserves 15–30 .. 105–120
        val points = (0..7200 step 5).map { t ->
            createPoint(timeSec = t.toLong(), power = 200, alpha1 = 0.80)
        }
        val result = HrvDurabilityCalculator.calculateDurability(points)
        assertEquals(HrvDurabilityStatus.VALID, result.status)
        assertEquals(HrvDurabilityRegime.LONG_ENDURANCE, result.regime)
        assertTrue(result.slices.isNotEmpty())

        assertEquals(15, result.slices[0].startMinute)
        assertEquals(30, result.slices[0].endMinute)
        assertNotNull(result.slices[0].meanNormalizedAlpha1)
        assertEquals(0.80, result.slices[0].meanNormalizedAlpha1!!, 0.001)

        val lastSlice = result.slices.last()
        assertEquals(105, lastSlice.startMinute)
        assertEquals(120, lastSlice.endMinute)
    }

    @Test
    @Tst("TST-PER-046.2")
    fun testSpeedBasedDurabilityForRunningWorkouts() {
        val points = (0..5400 step 5).map { t ->
            val a1 = if (t > 3600) 0.70 else 0.80
            createPoint(timeSec = t.toLong(), power = null, speedMps = 3.5, alpha1 = a1)
        }
        val result = HrvDurabilityCalculator.calculateDurability(points)
        assertEquals(HrvDurabilityStatus.VALID, result.status)
        assertEquals(HrvDurabilityRegime.LONG_ENDURANCE, result.regime)
        assertFalse(result.isPowerBased)
        assertEquals(3.5, result.referenceIntensity!!, 0.001)
        assertEquals(0.80, result.freshBaselineMean!!, 0.001)
        assertEquals(0.70, result.lateMean!!, 0.001)
        assertEquals(-12.5, result.durabilityDriftPct!!, 0.01)
    }

    @Test
    @Tst("TST-PER-046.6")
    fun testFormatRunningPaceReferenceMetricImperialAndNonPositiveGuards() {
        // Metric: 3.3333 m/s -> 5:00 min/km
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        val metricPace = formatRunningPaceReference(1000.0 / 300.0)
        assertEquals("5:00 min/km", metricPace)
        assertFalse(metricPace.contains("m/s"))

        // Imperial: 3.3333 m/s -> ~8:02 min/mile
        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)
        val imperialPace = formatRunningPaceReference(1000.0 / 300.0)
        assertTrue("Expected Imperial min/mile, got '$imperialPace'", imperialPace.endsWith("min/mile"))
        assertFalse(imperialPace.contains("m/s"))

        // Guards for zero, negative, NaN, Infinity
        assertEquals("--", formatRunningPaceReference(0.0))
        assertEquals("--", formatRunningPaceReference(-2.5))
        assertEquals("--", formatRunningPaceReference(Double.NaN))
        assertEquals("--", formatRunningPaceReference(Double.POSITIVE_INFINITY))
    }

    @Test
    @Tst("TST-PER-046.8")
    fun testMonday61MinRunFull1HzVsSpatiallySimplifiedVertices() {
        // Mirrors Monday's 61-min run (workout 8469, 3,661 1-Hz rows):
        // Fresh 10–25m (600..1500s): 397 matched rows at 2.161 m/s (7:43 min/km), 504 unmatched
        // Late 46–61m (2762..3661s): 486 matched rows at 2.161 m/s, 414 unmatched
        val refSpeed = 2.161
        val full1Hz = (1..3661).map { t ->
            val speed = when {
                t in 600..1500 -> if (t < 600 + 397) refSpeed else if (t < 600 + 397 + 252) 1.4 else 3.2
                t in 2762..3661 -> if (t < 2762 + 486) refSpeed else 3.2
                else -> refSpeed
            }
            val a1 = if (t > 2761) 0.72 else 0.43
            createPoint(timeSec = t.toLong(), power = null, speedMps = speed, alpha1 = a1, artifactRate = 0.3)
        }

        val fullResult = HrvDurabilityCalculator.calculateDurability(full1Hz)
        assertEquals(HrvDurabilityStatus.VALID, fullResult.status)
        assertEquals(HrvDurabilityRegime.MEDIUM_ENDURANCE, fullResult.regime)
        assertEquals(10, fullResult.freshWindowStartMin)
        assertEquals(25, fullResult.freshWindowEndMin)
        assertEquals(46, fullResult.lateWindowStartMin)
        assertEquals(61, fullResult.lateWindowEndMin)
        assertEquals(397L, fullResult.freshMatchedSeconds)
        assertEquals(486L, fullResult.lateMatchedSeconds)
        assertEquals(refSpeed, fullResult.referenceIntensity!!, 0.001)
        assertEquals(0.43, fullResult.freshBaselineMean!!, 0.001)
        assertEquals(0.72, fullResult.lateMean!!, 0.001)
        assertEquals(((0.72 - 0.43) / 0.43) * 100.0, fullResult.durabilityDriftPct!!, 0.05)

        // Spatially simplified ~395-vertex subset (~9.3 s spacing): 44 fresh-matched & 37 late-matched vertices.
        // Previously failed under global stepSec <= 5.0 s clamp (44*5=220s < 300s, 37*5=185s < 300s).
        val simplified = full1Hz.filterIndexed { idx, _ -> idx == 0 || idx == full1Hz.lastIndex || idx % 9 == 0 }
        assertTrue("Expected ~400 simplified vertices, got ${simplified.size}", simplified.size in 390..420)
        val simplifiedResult = HrvDurabilityCalculator.calculateDurability(simplified)
        assertEquals(HrvDurabilityStatus.VALID, simplifiedResult.status)
        assertEquals(HrvDurabilityRegime.MEDIUM_ENDURANCE, simplifiedResult.regime)
        assertTrue("Fresh integrated dt (${simplifiedResult.freshMatchedSeconds}s) must be >= 300s", simplifiedResult.freshMatchedSeconds >= 300L)
        assertTrue("Late integrated dt (${simplifiedResult.lateMatchedSeconds}s) must be >= 300s", simplifiedResult.lateMatchedSeconds >= 300L)
    }

    @Test
    @Tst("TST-PER-046.8")
    fun testIrregularDtPauseGapCappingDuplicateZeroAndUnmatchedGapIsolation() {
        // 1. Pause-gap capping: 300 s pause inside late window must be capped to MAX_SAMPLE_DT_SEC (30 s),
        //    so 200 s real matched + 300 s pause yields <= 230 s < 300 s (INSUFFICIENT_MATCHED_DATA).
        val pointsWithPause = mutableListOf<PathPoint>()
        for (t in 0..1500 step 5) {
            pointsWithPause.add(createPoint(timeSec = t.toLong(), power = null, speedMps = 3.0, alpha1 = 0.80))
        }
        // Late window for 50-min (3000s) run is (2100, 3000].
        // Add 200 s of real matched 1-Hz running (2101..2300), then a 300 s pause gap (2300 -> 2600),
        // then 10 s of matched running (2601..2610), then unmatched to 3000 s.
        pointsWithPause.add(createPoint(timeSec = 2100L, power = null, speedMps = 3.0, alpha1 = 0.72))
        for (t in 2101..2300) {
            pointsWithPause.add(createPoint(timeSec = t.toLong(), power = null, speedMps = 3.0, alpha1 = 0.72))
        }
        // Single 300 s pause jump to t = 2600 -> capped at 30 s
        pointsWithPause.add(createPoint(timeSec = 2600L, power = null, speedMps = 3.0, alpha1 = 0.72))
        for (t in 2601..2610) {
            pointsWithPause.add(createPoint(timeSec = t.toLong(), power = null, speedMps = 3.0, alpha1 = 0.72))
        }
        for (t in 2615..3000 step 5) {
            pointsWithPause.add(createPoint(timeSec = t.toLong(), power = null, speedMps = 5.0, alpha1 = 0.72))
        }
        val pauseResult = HrvDurabilityCalculator.calculateDurability(pointsWithPause)
        assertEquals(HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA, pauseResult.status)
        assertEquals(200L + HrvDurabilityCalculator.MAX_SAMPLE_DT_SEC + 10L, pauseResult.lateMatchedSeconds)

        // 2. Duplicate timestamps contribute 0 s and unmatched sprint rows do NOT inflate dt across the sprint.
        val pointsWithDuplicatesAndSprint = mutableListOf<PathPoint>()
        for (t in 0..1500 step 5) {
            pointsWithDuplicatesAndSprint.add(createPoint(timeSec = t.toLong(), power = null, speedMps = 3.0, alpha1 = 0.80))
        }
        pointsWithDuplicatesAndSprint.add(createPoint(timeSec = 2100L, power = null, speedMps = 3.0, alpha1 = 0.72))
        // 100 duplicate rows at t = 2105 must count as 5 s total (first row dt = 5, 99 duplicates dt = 0)
        repeat(100) {
            pointsWithDuplicatesAndSprint.add(createPoint(timeSec = 2105L, power = null, speedMps = 3.0, alpha1 = 0.72))
        }
        // 500 s of unmatched sprint at 1-Hz (2106..2605), followed by 1 matched row at 2606 (dt = 1 s, NOT 501 s)
        for (t in 2106..2605) {
            pointsWithDuplicatesAndSprint.add(createPoint(timeSec = t.toLong(), power = null, speedMps = 5.0, alpha1 = 0.72))
        }
        pointsWithDuplicatesAndSprint.add(createPoint(timeSec = 2606L, power = null, speedMps = 3.0, alpha1 = 0.72))
        pointsWithDuplicatesAndSprint.add(createPoint(timeSec = 3000L, power = null, speedMps = 5.0, alpha1 = 0.72))
        val dupResult = HrvDurabilityCalculator.calculateDurability(pointsWithDuplicatesAndSprint)
        assertEquals(HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA, dupResult.status)
        assertEquals(6L, dupResult.lateMatchedSeconds)
    }

    @Test
    @Tst("TST-PER-046.8")
    fun testSampleUniformHrvTelemetryBoundsSizePreservesHrvRowsAndTailDuration() {
        // Non-HRV points -> empty
        val nonHrv = (0..100).map { createPoint(timeSec = it.toLong(), alpha1 = null, artifactRate = null) }
        assertTrue(HrvDurabilityCalculator.sampleUniformHrvTelemetry(nonHrv).isEmpty())

        // 3,661 1-Hz points with trailing 30 s cooldown without HRV -> <= 800 uniform points + end timeSec preserved
        val run1Hz = (0..3660).map { t ->
            createPoint(
                timeSec = t.toLong(),
                power = null,
                speedMps = 2.161,
                alpha1 = if (t <= 3630) 0.75 else null
            )
        }
        val sampled = HrvDurabilityCalculator.sampleUniformHrvTelemetry(run1Hz)
        assertTrue("Sampled HRV path must be bounded <= 800, got ${sampled.size}", sampled.size <= HrvDurabilityCalculator.MAX_HRV_TELEMETRY_POINTS)
        assertTrue("Sampled HRV path must retain dense uniform points, got ${sampled.size}", sampled.size >= 600)
        assertEquals(3660L, sampled.last().timeSec)

        // Sparse 5-s HRV rows embedded in 1-Hz table (732 HRV rows <= 800) -> zero HRV rows lost
        val sparseHrv = (0..3660).map { t ->
            createPoint(
                timeSec = t.toLong(),
                power = null,
                speedMps = 2.161,
                alpha1 = if (t % 5 == 0) 0.75 else null
            )
        }
        val sampledSparse = HrvDurabilityCalculator.sampleUniformHrvTelemetry(sparseHrv)
        assertEquals(733, sampledSparse.size)
        assertTrue(sampledSparse.all { it.hrvDfaA1 != null })
    }
}
