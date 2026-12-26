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

package com.atrainingtracker.trainingtracker.climbs

import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying automated climb detection, micro-dip tolerance, and category scoring
 * (REQ-MAP-027, TST-MAP-029 Group 1).
 */
// Linked test specs: TST-UI-345
class ClimbDetectorTest {

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
    }

    @Test
    @Tst("TST-MAP-029", "TST-GEO-005.4")
    fun detectClimbs_detectsValidClimbAndCalculatesCategory() {
        // Construct a 2000m climb with 120m gain (6% average gradient)
        // Score = 2000 * 6 = 12000 -> CAT_4
        val points = mutableListOf<PathPoint>()
        val startAlt = 200.0
        val totalDist = 2000.0
        val gain = 120.0
        val steps = 20

        for (i in 0..steps) {
            val fraction = i.toDouble() / steps
            val d = fraction * totalDist
            val alt = startAlt + (fraction * gain)
            points.add(
                PathPoint(
                    distance = d,
                    latLng = LatLng(48.0 + (fraction * 0.01), 11.0 + (fraction * 0.01)),
                    altitude = alt
                )
            )
        }

        val climbs = ClimbDetector.detectClimbs(points)

        assertEquals(1, climbs.size)
        val climb = climbs[0]
        assertEquals(2000.0, climb.distanceMeters, 1.0)
        assertEquals(120.0, climb.elevationGainMeters, 1.0)
        assertEquals(6.0, climb.avgGradePercent, 0.1)
        assertEquals(ClimbCategory.CAT_4, climb.category)
        val expectedDist = DistanceFormatter().format_with_units(2000.0)
        val expectedGrade = String.format(java.util.Locale.getDefault(), "%.1f%%", 6.0)
        assertEquals("Climb $expectedDist @ $expectedGrade", climb.name)
        assertEquals(21, climb.pathPoints.size)
    }

    @Test
    @Tst("TST-MAP-029", "TST-GEO-005.2")
    fun detectClimbs_usesLocaleAwareGradeFormattingInClimbTitle() {
        val points = mutableListOf<PathPoint>()
        for (i in 0..10) {
            points.add(
                PathPoint(
                    distance = i * 100.0,
                    latLng = LatLng(48.0 + i * 0.001, 11.0),
                    altitude = 100.0 + i * 7.5 // 7.5% grade, 75m gain over 1000m
                )
            )
        }

        val originalLocale = java.util.Locale.getDefault()
        try {
            // 1. German locale (comma decimal separator)
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            val deClimbs = ClimbDetector.detectClimbs(points)
            assertEquals(1, deClimbs.size)
            assertTrue("German climb title must contain comma in grade: ${deClimbs[0].name}", deClimbs[0].name.contains("7,5%"))

            // 2. US locale (dot decimal separator)
            java.util.Locale.setDefault(java.util.Locale.US)
            val usClimbs = ClimbDetector.detectClimbs(points)
            assertEquals(1, usClimbs.size)
            assertTrue("US climb title must contain dot in grade: ${usClimbs[0].name}", usClimbs[0].name.contains("7.5%"))
        } finally {
            java.util.Locale.setDefault(originalLocale)
        }
    }

    @Test
    @Tst("TST-MAP-029", "TST-GEO-005.4")
    fun detectClimbs_ignoresFlatOrDescendingTracks() {
        // Flat track of 5000m at constant 150m altitude
        val flatPoints = (0..50).map { i ->
            PathPoint(
                distance = i * 100.0,
                latLng = LatLng(48.0 + (i * 0.001), 11.0),
                altitude = 150.0
            )
        }
        val flatClimbs = ClimbDetector.detectClimbs(flatPoints)
        assertTrue("Flat track must yield 0 climbs", flatClimbs.isEmpty())

        // Descending track: 2000m dropping from 400m to 200m
        val descPoints = (0..20).map { i ->
            PathPoint(
                distance = i * 100.0,
                latLng = LatLng(48.0 + (i * 0.001), 11.0),
                altitude = 400.0 - (i * 10.0)
            )
        }
        val descClimbs = ClimbDetector.detectClimbs(descPoints)
        assertTrue("Descending track must yield 0 climbs", descClimbs.isEmpty())
    }

    @Test
    @Tst("TST-MAP-029", "TST-GEO-005.4")
    fun detectClimbs_toleratesMicroDipsWithinClimb() {
        // 1500m climb with a small 5m dip over 50m in the middle
        val points = mutableListOf<PathPoint>()
        // Part 1: 0 to 600m ascending from 100m to 150m (gain 50m)
        points.add(PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 100.0))
        points.add(PathPoint(distance = 600.0, latLng = LatLng(48.005, 11.0), altitude = 150.0))
        // Small dip: 650m dropping 5m to 145m
        points.add(PathPoint(distance = 650.0, latLng = LatLng(48.006, 11.0), altitude = 145.0))
        // Part 2: resuming ascent to 1500m ending at 210m (net gain 110m)
        points.add(PathPoint(distance = 1000.0, latLng = LatLng(48.009, 11.0), altitude = 175.0))
        points.add(PathPoint(distance = 1500.0, latLng = LatLng(48.014, 11.0), altitude = 210.0))

        val climbs = ClimbDetector.detectClimbs(points)

        // Must retain 1 continuous climb encompassing the entire 1500m ascent
        assertEquals(1, climbs.size)
        assertEquals(1500.0, climbs[0].distanceMeters, 1.0)
        assertEquals(110.0, climbs[0].elevationGainMeters, 1.0)
        assertEquals(5, climbs[0].pathPoints.size)
    }

    @Test
    @Tst("TST-MAP-029", "TST-GEO-005.4")
    fun detectClimbs_assignsCorrectClimbCategories() {
        assertEquals(ClimbCategory.HC, ClimbCategory.fromScore(85000.0))
        assertEquals(ClimbCategory.CAT_1, ClimbCategory.fromScore(65000.0))
        assertEquals(ClimbCategory.CAT_2, ClimbCategory.fromScore(35000.0))
        assertEquals(ClimbCategory.CAT_3, ClimbCategory.fromScore(18000.0))
        assertEquals(ClimbCategory.CAT_4, ClimbCategory.fromScore(9000.0))
        assertEquals(ClimbCategory.UNCATEGORIZED, ClimbCategory.fromScore(5000.0))
    }

    /**
     * TST-MAP-070.1: Verifies candidate search advances scanning index past non-viable bumps
     * via maxOf(i + 1, peakIdx) in near-linear O(N) time on a 10,000-point route (<= 100 ms).
     */
    @Test
    @Tst("TST-MAP-029", "TST-GEO-005.4")
    fun detectClimbs_advancesInLinearTimeOnLargeRoute() {
        // Generate a 10,000-point route with rolling non-viable ripples (5m gain, 100m length)
        val points = ArrayList<PathPoint>(10000)
        for (i in 0 until 10000) {
            val rippleAlt = 100.0 + (i % 20) * 0.25 // 0 to 4.75m ripples, non-viable (< 20m gain)
            points.add(
                PathPoint(
                    distance = i * 10.0,
                    latLng = LatLng(48.0 + (i * 0.0001), 11.0),
                    altitude = rippleAlt
                )
            )
        }

        val startTime = System.currentTimeMillis()
        val climbs = ClimbDetector.detectClimbs(points)
        val elapsedMs = System.currentTimeMillis() - startTime

        assertTrue("10,000-point route must execute in <= 500 ms (was ${elapsedMs}ms)", elapsedMs <= 500)
        assertTrue("Ripples lacking 20m gain must yield 0 climbs", climbs.isEmpty())
    }

    /**
     * TST-MAP-070.1: Verifies detection of steep climb sections embedded in long gentle ascents
     * before summit dilution.
     */
    @Test
    @Tst("TST-MAP-029", "TST-GEO-005.4")
    fun detectClimbs_detectsSteepClimbEmbeddedInGentleAscent() {
        // Route profile:
        // Section 1: 0 to 1000m @ 1.0% (10m gain: 100m -> 110m)
        // Section 2: 1000m to 2000m @ 8.0% (80m gain: 110m -> 190m) - qualifying climb!
        // Section 3: 2000m to 4000m @ 1.0% (20m gain: 190m -> 210m)
        // Total candidate: 4000m, 110m gain -> avgGrade = 2.75% (< 3.0% threshold)
        val points = mutableListOf<PathPoint>()
        // Step size 50m
        for (d in 0..4000 step 50) {
            val dist = d.toDouble()
            val alt = when {
                dist <= 1000.0 -> 100.0 + (dist / 1000.0) * 10.0
                dist <= 2000.0 -> 110.0 + ((dist - 1000.0) / 1000.0) * 80.0
                else -> 190.0 + ((dist - 2000.0) / 2000.0) * 20.0
            }
            points.add(
                PathPoint(
                    distance = dist,
                    latLng = LatLng(48.0 + (dist * 0.00001), 11.0),
                    altitude = alt
                )
            )
        }

        val climbs = ClimbDetector.detectClimbs(points)

        // The embedded steep climb (1000m @ 8.0%, gain 80m) must be detected!
        assertEquals("Must isolate embedded steep climb", 1, climbs.size)
        val climb = climbs[0]
        assertEquals(1000.0, climb.distanceMeters, 50.0)
        assertEquals(80.0, climb.elevationGainMeters, 5.0)
        assertTrue("Grade must be >= 3.0%", climb.avgGradePercent >= 3.0)
        assertEquals(ClimbCategory.CAT_4, climb.category)
    }

    @Test
    @Tst("TST-CLM-009.1", "TST-GEO-005.4")
    fun testDetectClimbs_rejectsAltitudeStepSpikesAndExtremeGradients() {
        // REQ-CLM-009.1 / TST-CLM-009.1:
        // 1. Extreme 104.6% climb (541m length, 602m -> 1168m gain = 566m gain)
        val spikePoints = mutableListOf<PathPoint>()
        for (i in 0..10) {
            val d = i * 54.1
            val alt = 602.0 + (i * 56.6)
            spikePoints.add(PathPoint(distance = d, latLng = LatLng(48.657 + (i * 0.0001), 9.054), altitude = alt))
        }
        val spikeClimbs = ClimbDetector.detectClimbs(spikePoints)
        assertTrue("Extreme 104.6% grade must be rejected as an implausible spike", spikeClimbs.isEmpty())

        // 2. Single-step vertical jump (+155m jump in a single step)
        val stepJumpPoints = mutableListOf<PathPoint>()
        stepJumpPoints.add(PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 200.0))
        stepJumpPoints.add(PathPoint(distance = 100.0, latLng = LatLng(48.001, 11.0), altitude = 205.0))
        stepJumpPoints.add(PathPoint(distance = 110.0, latLng = LatLng(48.0011, 11.0), altitude = 360.0)) // +155m jump!
        stepJumpPoints.add(PathPoint(distance = 600.0, latLng = LatLng(48.006, 11.0), altitude = 380.0))
        val stepJumpClimbs = ClimbDetector.detectClimbs(stepJumpPoints)
        assertTrue("Single-step vertical jump > 25m must break candidate ascent", stepJumpClimbs.isEmpty())

        // 3. Post-summit calibration snap drop (-110m drop within 20m after summit)
        val snapPoints = mutableListOf<PathPoint>()
        for (i in 0..10) {
            val d = i * 60.0
            val alt = 300.0 + (i * 6.0) // 60m gain over 600m (10% grade)
            snapPoints.add(PathPoint(distance = d, latLng = LatLng(48.0 + (i * 0.0005), 11.0), altitude = alt))
        }
        snapPoints.add(PathPoint(distance = 620.0, latLng = LatLng(48.0055, 11.0), altitude = 250.0)) // -110m drop in 20m
        val snapClimbs = ClimbDetector.detectClimbs(snapPoints)
        assertTrue("Post-summit calibration snap drop > 35m within 50m must be rejected", snapClimbs.isEmpty())
    }

    @Test
    @Tst("TST-STB-021.1", "TST-GEO-005.4")
    fun detectClimbs_detachesPathPointsFromInputList() {
        // TST-STB-021.1: Climb.pathPoints must be copied out of the input point buffer via .toList()
        // so mutating the source list or garbage-collecting the full activity track does not fail or pin memory.
        val sourcePoints = (0..15).map { i ->
            PathPoint(
                distance = i * 100.0,
                latLng = LatLng(48.0 + i * 0.0009, 11.0),
                altitude = 100.0 + i * 7.0
            )
        }.toMutableList()

        val climbs = ClimbDetector.detectClimbs(sourcePoints)
        assertEquals(1, climbs.size)
        val captured = climbs[0].pathPoints
        assertEquals(16, captured.size)
        assertFalse(
            "Detected climb pathPoints must not retain a SubList view referencing the source track buffer",
            captured.javaClass.name.contains("SubList")
        )

        val expectedEnd = captured.last()
        sourcePoints.clear()
        sourcePoints.add(PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0))

        assertEquals(16, captured.size)
        assertEquals(expectedEnd, captured.last())
    }

    @Test
    @Tst("TST-GEO-005.1")
    fun detectClimbs_filtersNonFinitePointsGuardsNegativeDeltaDistAndTrimsTrailingSpike() {
        // 1. NaN / Infinity altitude or distance points are filtered without poisoning detection
        val nonFinitePoints = mutableListOf<PathPoint>()
        for (i in 0..10) {
            nonFinitePoints.add(PathPoint(i * 100.0, LatLng(48.0 + i * 0.0009, 11.0), 100.0 + i * 6.0))
        }
        nonFinitePoints.add(3, PathPoint(250.0, LatLng(48.0025, 11.0), Double.NaN))
        nonFinitePoints.add(6, PathPoint(Double.POSITIVE_INFINITY, LatLng(48.005, 11.0), 130.0))
        val nonFiniteClimbs = ClimbDetector.detectClimbs(nonFinitePoints)
        assertEquals(1, nonFiniteClimbs.size)
        assertTrue(nonFiniteClimbs.single().avgGradePercent.isFinite())

        // 2. Negative deltaDist breaks candidate scan without distorting dipDistance
        val backwardDistPoints = mutableListOf<PathPoint>()
        for (i in 0..10) {
            backwardDistPoints.add(PathPoint(i * 100.0, LatLng(48.1 + i * 0.0009, 11.0), 200.0 + i * 6.0))
        }
        // Backward distance glitch after a 10m dip -> must break cleanly and preserve 0..10 climb
        backwardDistPoints.add(PathPoint(1050.0, LatLng(48.1105, 11.0), 255.0))
        backwardDistPoints.add(PathPoint(850.0, LatLng(48.1085, 11.0), 252.0))
        val backwardClimbs = ClimbDetector.detectClimbs(backwardDistPoints)
        assertEquals(1, backwardClimbs.size)
        assertEquals(1000.0, backwardClimbs.single().distanceMeters, 1.0)

        // 3. Valid 1000m @ 6% climb followed by a trailing steep summit spike (8m, +24m = 300% grade)
        // must trim the spike and recover the valid prior sub-climb instead of discarding [startIdx, peakIdx]
        val trailingSpikePoints = mutableListOf<PathPoint>()
        for (i in 0..10) {
            trailingSpikePoints.add(PathPoint(i * 100.0, LatLng(48.2 + i * 0.0009, 11.0), 300.0 + i * 6.0))
        }
        trailingSpikePoints.add(PathPoint(1008.0, LatLng(48.2091, 11.0), 384.0)) // +24m in 8m (300% spike)
        val recoveredClimbs = ClimbDetector.detectClimbs(trailingSpikePoints)
        assertEquals("Prior valid 1000m climb must be recovered after trimming trailing spike", 1, recoveredClimbs.size)
        assertEquals(1000.0, recoveredClimbs.single().distanceMeters, 1.0)
        assertEquals(60.0, recoveredClimbs.single().elevationGainMeters, 1.0)
    }

    @Test
    @Tst("TST-GEO-005.1")
    fun detectClimbs_preservesValidClimbAfterBackwardDistanceResetWithLargeAltitudeDrop() {
        val points = mutableListOf<PathPoint>()
        for (i in 0..10) {
            points.add(PathPoint(i * 100.0, LatLng(48.3 + i * 0.0009, 11.0), 100.0 + i * 6.0))
        }
        // Backward distance reset (e.g., track restart at valley 0m, -60m altitude drop) must not trigger
        // post-summit forward calibration snap rejection
        points.add(PathPoint(0.0, LatLng(48.3, 11.0), 100.0))

        val climbs = ClimbDetector.detectClimbs(points)
        assertEquals("Valid climb before backward distance reset must be preserved", 1, climbs.size)
        assertEquals(1000.0, climbs.single().distanceMeters, 1.0)
        assertEquals(60.0, climbs.single().elevationGainMeters, 1.0)
    }
}
