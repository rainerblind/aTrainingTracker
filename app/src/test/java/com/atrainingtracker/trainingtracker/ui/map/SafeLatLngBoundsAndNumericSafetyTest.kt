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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.climbs.calculateClimbBounds
import com.atrainingtracker.trainingtracker.ui.clusters.computeSplitClusterBounds
import com.atrainingtracker.trainingtracker.ui.clusters.resolveClusterMapBounds
import com.atrainingtracker.trainingtracker.ui.routes.computeExplicitRouteBounds
import com.atrainingtracker.trainingtracker.ui.segments.computeExplicitSegmentBounds
import com.atrainingtracker.trainingtracker.util.safeCoerceIn
import com.atrainingtracker.trainingtracker.util.safeNonNegativeRoundToInt
import com.atrainingtracker.trainingtracker.util.safeRoundToInt
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests verifying [buildValidatedLatLngBounds], all 6 in-scope map bounds builders,
 * and [safeRoundToInt] / [safeCoerceIn] finite safety (`REQ-STB-058.3`, `REQ-STB-058.5`).
 */
class SafeLatLngBoundsAndNumericSafetyTest {

    @Tst("TST-STB-058.3")
    @Test
    fun buildValidatedLatLngBounds_rejectsInvertedNullIslandOutOfRangeAndNonFinite_preservesAntimeridianAndPolarClamp() {
        // Inverted minLat > maxLat must return null without throwing IllegalArgumentException
        assertNull(buildValidatedLatLngBounds(minLat = 49.0, minLng = 11.0, maxLat = 48.0, maxLng = 12.0))
        // Null-Island corners must be rejected
        assertNull(buildValidatedLatLngBounds(minLat = 0.0, minLng = 0.0, maxLat = 48.5, maxLng = 11.5))
        assertNull(buildValidatedLatLngBounds(minLat = 1e-6, minLng = -1e-6, maxLat = 48.5, maxLng = 11.5))
        // Non-finite and out-of-range coordinates must return null
        assertNull(buildValidatedLatLngBounds(Double.NaN, 11.0, 48.5, 11.5))
        assertNull(buildValidatedLatLngBounds(48.0, Double.POSITIVE_INFINITY, 48.5, 11.5))
        assertNull(buildValidatedLatLngBounds(-95.0, 11.0, 48.5, 11.5))

        // Antimeridian longitude wrap (minLng > maxLng) is preserved
        val antimeridian = buildValidatedLatLngBounds(minLat = -18.0, minLng = 179.0, maxLat = -17.0, maxLng = -179.0)
        assertNotNull(antimeridian)
        assertEquals(179.0, antimeridian!!.southwest.longitude, 0.0001)
        assertEquals(-179.0, antimeridian.northeast.longitude, 0.0001)

        // Point iterable filters Null-Island & NaN, returning null when only invalid points exist
        assertNull(buildValidatedLatLngBounds(listOf(LatLng(0.0, 0.0), LatLng(Double.NaN, 11.0), null)))

        // Polar zero-area expansion clamps latitude to [-90, 90] and wraps longitude into [-180, 180)
        val polarBounds = buildValidatedLatLngBounds(
            points = listOf(LatLng(89.9999, 179.9999)),
            zeroAreaPadDeg = 0.01
        )
        assertNotNull(polarBounds)
        assertTrue(polarBounds!!.northeast.latitude <= 90.0)
        assertTrue(polarBounds.southwest.latitude >= -90.0)
        assertTrue(polarBounds.northeast.longitude in -180.0..<180.0)
        assertTrue(polarBounds.southwest.longitude in -180.0..<180.0)

        // Non-finite or non-positive zeroAreaPadDeg leaves single-point bounds unexpanded without throwing
        val unpadded = buildValidatedLatLngBounds(
            points = listOf(LatLng(48.137, 11.576)),
            zeroAreaPadDeg = Double.NaN
        )
        assertNotNull(unpadded)
        assertEquals(48.137, unpadded!!.southwest.latitude, 0.0001)
    }

    @Tst("TST-STB-058.3")
    @Test
    fun allSixInScopeMapBuilders_rejectInvertedOrNullIslandAndFallBackToValidPoints() {
        val invertedRoute = RouteSummary(
            id = 1L, externalId = "r1", name = "Bad", description = "", isSelected = false,
            distance = 1000.0, elevationGain = 10.0, bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX, syncedAt = 0L,
            minLat = 49.0, maxLat = 48.0, minLng = 11.0, maxLng = 12.0
        )
        assertNull(computeExplicitRouteBounds(invertedRoute))

        val nullIslandSegment = SegmentSummary(
            stravaId = 1L, name = "Seg", bSportType = BSportType.BIKE,
            climbCategory_raw = 0, climbCategory = "", prTime_raw = 0, prTime = "--:--",
            city = "", distance = "1 km", distance_raw = 1000.0,
            averageGrade_raw = 5.0, averageGrade = "5%", maxGrade = "8%",
            elevationGain_raw = 50.0, elevationGain = "50 m",
            elevationMin = "100 m", elevationMax = "150 m", map_polyline = "",
            minLat = 0.0, minLng = 0.0, maxLat = 48.2, maxLng = 11.6
        )
        assertNull(computeExplicitSegmentBounds(nullIslandSegment))

        // WorkoutClusterMapThumbnail falls back from inverted box bounds to valid start/end/apex
        val thumbFallback = resolveClusterMapBounds(
            minLat = 49.0, maxLat = 48.0, minLng = 11.0, maxLng = 12.0,
            start = LatLng(48.10, 11.50), end = LatLng(48.12, 11.52), apex = LatLng(48.15, 11.55)
        )
        assertNotNull(thumbFallback)
        assertEquals(48.10, thumbFallback!!.southwest.latitude, 0.0001)
        assertEquals(48.15, thumbFallback.northeast.latitude, 0.0001)

        // WorkoutClusterSplitSheet falls back from Null-Island box to valid start/end/apex
        val clusterWithBadBox = WorkoutCluster(
            id = 7L, name = "Loop", probableSportId = 1L,
            startLat = 48.10, startLng = 11.50,
            endLat = 48.10, endLng = 11.50, maxDispLat = 48.20, maxDispLng = 11.60,
            refDistance = 10000.0, hitCount = 3, bSportType = BSportType.BIKE,
            minLat = 0.0, minLng = 0.0, maxLat = 48.2, maxLng = 11.6
        )
        val splitFallback = computeSplitClusterBounds(clusterWithBadBox)
        assertNotNull(splitFallback)
        assertEquals(48.10, splitFallback!!.southwest.latitude, 0.0001)
        assertEquals(48.20, splitFallback.northeast.latitude, 0.0001)

        // ClimbDetailSheet rejects all-Null-Island climbs cleanly
        val nullIslandClimb = Climb(
            id = 2L, name = "Null Climb", startLat = 0.0, startLng = 0.0,
            endLat = 0.0, endLng = 0.0, distanceMeters = 500.0, elevationGainMeters = 50.0,
            avgGradePercent = 10.0, maxGradePercent = 12.0, category = ClimbCategory.CAT_4,
            pathPoints = emptyList()
        )
        assertNull(calculateClimbBounds(nullIslandClimb))
    }

    @Tst("TST-STB-058.5")
    @Test
    fun numericSafetyHelpers_guardNaNInfinityOverflowAndInvertedBounds() {
        assertEquals(42, 42.4.safeRoundToInt())
        assertEquals(0, Double.NaN.safeRoundToInt())
        assertEquals(7, Double.POSITIVE_INFINITY.safeRoundToInt(fallback = 7))
        assertEquals(Int.MAX_VALUE, 1e20.safeRoundToInt())
        assertEquals(Int.MIN_VALUE, (-1e20).safeRoundToInt())
        assertEquals(0, (-12.5).safeNonNegativeRoundToInt())
        assertEquals(0, Double.NaN.safeNonNegativeRoundToInt())

        assertEquals(200, 199.6f.safeRoundToInt())
        assertEquals(50, Float.NaN.safeRoundToInt(fallback = 50))
        assertEquals(50, Float.NEGATIVE_INFINITY.safeRoundToInt(fallback = 50))

        assertEquals(0.5f, Float.NaN.safeCoerceIn(0f, 1f, fallback = 0.5f), 0.0001f)
        assertEquals(1f, 5f.safeCoerceIn(0f, 1f, fallback = 0.5f), 0.0001f)
        assertEquals(0.5f, 0.8f.safeCoerceIn(min = 2f, max = 1f, fallback = 0.5f), 0.0001f)
        assertEquals(0f, Float.NaN.safeCoerceIn(min = Float.NaN, max = 1f, fallback = Float.POSITIVE_INFINITY), 0.0001f)
    }
}
