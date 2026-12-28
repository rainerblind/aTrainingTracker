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

package com.atrainingtracker.trainingtracker.ui.routes

import com.atrainingtracker.trainingtracker.testing.Tst

import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying multi-stage proximity ranking and tie-breaking for RouteProximityRanker
 * (REQ-MAP-024 / TST-MAP-026 / ATT-1835).
 */
// Linked test specs: TST-UI-270
class RouteProximityRankerTest {

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun createRoute(
        id: Long,
        name: String,
        sportType: BSportType = BSportType.BIKE,
        distance: Double = 10000.0,
        syncedAt: Long = 1000L,
        startLat: Double = 48.137,
        startLng: Double = 11.576,
        secondLat: Double = 48.138,
        secondLng: Double = 11.577
    ): RouteWithPath {
        val summary = RouteSummary(
            id = id,
            externalId = "ext_$id",
            name = name,
            description = "Description for $name",
            isSelected = false,
            distance = distance,
            elevationGain = 100.0,
            bSportType = sportType,
            source = RouteSource.LOCAL_GPX,
            syncedAt = syncedAt
        )
        val path = listOf(
            PathPoint(0.0, LatLng(startLat, startLng), 500.0),
            PathPoint(200.0, LatLng(secondLat, secondLng), 505.0)
        )
        return RouteWithPath(summary = summary, path = path)
    }

    @Tst("TST-MAP-026", "TST-UI-270")
    @Test
    fun testFilterAndRankRoutes_filtersStrictlyWithinRadius() {
        val userLocation = LatLng(48.137, 11.576)

        // Route A starts ~400m away (lat + 0.0036 is ~400m)
        val routeNear = createRoute(1L, "Route Near", syncedAt = 1000L, startLat = 48.1406, startLng = 11.576)
        // Route B starts ~800m away
        val routeMid = createRoute(2L, "Route Mid", syncedAt = 2000L, startLat = 48.1442, startLng = 11.576)
        // Route C starts ~1500m away (> 1000m)
        val routeFar = createRoute(3L, "Route Far", syncedAt = 3000L, startLat = 48.1505, startLng = 11.576)

        val result = RouteProximityRanker.filterAndRankRoutes(
            routes = listOf(routeFar, routeMid, routeNear),
            currentLocation = userLocation,
            radiusMeters = 1000.0f
        )

        assertEquals("Should only include routes within 1000m radius", 2, result.size)
        assertTrue(result.none { it.summary.id == 3L })
    }

    @Test
    fun testFilterAndRankRoutes_sortsByRecencyDescending() {
        val userLocation = LatLng(48.137, 11.576)

        // Route A is closer (~300m) but older syncedAt (1000L)
        val routeOlder = createRoute(1L, "Older Route", syncedAt = 1000L, startLat = 48.1397, startLng = 11.576)
        // Route B is farther (~800m) but newer syncedAt (5000L)
        val routeNewer = createRoute(2L, "Newer Route", syncedAt = 5000L, startLat = 48.1442, startLng = 11.576)

        val result = RouteProximityRanker.filterAndRankRoutes(
            routes = listOf(routeOlder, routeNewer),
            currentLocation = userLocation,
            radiusMeters = 1000.0f
        )

        assertEquals(2, result.size)
        assertEquals("Most recently ridden route must be first (Zuletzt gefahren)", 2L, result[0].summary.id)
        assertEquals(1L, result[1].summary.id)
    }

    @Test
    fun testFilterAndRankRoutes_nullLocation_returnsEmptyList() {
        val route = createRoute(1L, "Any Route", syncedAt = 5000L)
        val result = RouteProximityRanker.filterAndRankRoutes(
            routes = listOf(route),
            currentLocation = null,
            radiusMeters = 1000.0f
        )
        assertTrue("Null location must return empty list as distance cannot be determined", result.isEmpty())
    }

    @Test
    fun testFilterAndRankRoutes_customRadius() {
        val userLocation = LatLng(48.137, 11.576)
        // Route at ~700m
        val route = createRoute(1L, "Route 700m", startLat = 48.1433, startLng = 11.576)

        val resultSmallRadius = RouteProximityRanker.filterAndRankRoutes(
            routes = listOf(route),
            currentLocation = userLocation,
            radiusMeters = 500.0f
        )
        assertTrue("Route at 700m should be excluded for 500m radius", resultSmallRadius.isEmpty())

        val resultLargeRadius = RouteProximityRanker.filterAndRankRoutes(
            routes = listOf(route),
            currentLocation = userLocation,
            radiusMeters = 1000.0f
        )
        assertEquals(1, resultLargeRadius.size)
    }

    @Test
    fun testFilterAndRankRoutes_filtersBySportType_bikeActive() {
        val userLocation = LatLng(48.137, 11.576)
        val bikeRoute = createRoute(1L, "Bike Route", sportType = BSportType.BIKE, startLat = 48.138, startLng = 11.576)
        val runRoute = createRoute(2L, "Run Route", sportType = BSportType.RUN, startLat = 48.138, startLng = 11.576)
        val unknownRoute = createRoute(3L, "Generic Route", sportType = BSportType.UNKNOWN, startLat = 48.138, startLng = 11.576)

        val result = RouteProximityRanker.filterAndRankRoutes(
            routes = listOf(bikeRoute, runRoute, unknownRoute),
            currentLocation = userLocation,
            radiusMeters = 1000.0f,
            activeSport = BSportType.BIKE
        )

        assertEquals(2, result.size)
        assertTrue("Bike route must be included", result.any { it.summary.id == 1L })
        assertTrue("Untagged/Unknown route must be included as fallback", result.any { it.summary.id == 3L })
        assertTrue("Run route must be excluded when active sport is BIKE", result.none { it.summary.id == 2L })
    }

    @Test
    fun testFilterAndRankRoutes_filtersBySportType_runActive() {
        val userLocation = LatLng(48.137, 11.576)
        val bikeRoute = createRoute(1L, "Bike Route", sportType = BSportType.BIKE, startLat = 48.138, startLng = 11.576)
        val runRoute = createRoute(2L, "Run Route", sportType = BSportType.RUN, startLat = 48.138, startLng = 11.576)
        val unknownRoute = createRoute(3L, "Generic Route", sportType = BSportType.UNKNOWN, startLat = 48.138, startLng = 11.576)

        val result = RouteProximityRanker.filterAndRankRoutes(
            routes = listOf(bikeRoute, runRoute, unknownRoute),
            currentLocation = userLocation,
            radiusMeters = 1000.0f,
            activeSport = BSportType.RUN
        )

        assertEquals(2, result.size)
        assertTrue("Run route must be included", result.any { it.summary.id == 2L })
        assertTrue("Untagged/Unknown route must be included as fallback", result.any { it.summary.id == 3L })
        assertTrue("Bike route must be excluded when active sport is RUN", result.none { it.summary.id == 1L })
    }

    @Test
    fun testFilterAndRankRoutes_filtersBySportType_unknownActive_returnsAll() {
        val userLocation = LatLng(48.137, 11.576)
        val bikeRoute = createRoute(1L, "Bike Route", sportType = BSportType.BIKE, startLat = 48.138, startLng = 11.576)
        val runRoute = createRoute(2L, "Run Route", sportType = BSportType.RUN, startLat = 48.138, startLng = 11.576)
        val unknownRoute = createRoute(3L, "Generic Route", sportType = BSportType.UNKNOWN, startLat = 48.138, startLng = 11.576)

        val result = RouteProximityRanker.filterAndRankRoutes(
            routes = listOf(bikeRoute, runRoute, unknownRoute),
            currentLocation = userLocation,
            radiusMeters = 1000.0f,
            activeSport = BSportType.UNKNOWN
        )

        assertEquals("When active sport is UNKNOWN, all routes within radius must be included", 3, result.size)
    }

    @Test
    fun testMatchesSport_invariants() {
        // null active sport allows everything
        assertTrue(RouteProximityRanker.matchesSport(BSportType.BIKE, null))
        assertTrue(RouteProximityRanker.matchesSport(BSportType.RUN, null))
        assertTrue(RouteProximityRanker.matchesSport(BSportType.UNKNOWN, null))

        // UNKNOWN active sport allows everything
        assertTrue(RouteProximityRanker.matchesSport(BSportType.BIKE, BSportType.UNKNOWN))
        assertTrue(RouteProximityRanker.matchesSport(BSportType.RUN, BSportType.UNKNOWN))
        assertTrue(RouteProximityRanker.matchesSport(BSportType.UNKNOWN, BSportType.UNKNOWN))

        // BIKE active sport
        assertTrue(RouteProximityRanker.matchesSport(BSportType.BIKE, BSportType.BIKE))
        assertTrue(RouteProximityRanker.matchesSport(BSportType.UNKNOWN, BSportType.BIKE))
        org.junit.Assert.assertFalse(RouteProximityRanker.matchesSport(BSportType.RUN, BSportType.BIKE))

        // RUN active sport
        assertTrue(RouteProximityRanker.matchesSport(BSportType.RUN, BSportType.RUN))
        assertTrue(RouteProximityRanker.matchesSport(BSportType.UNKNOWN, BSportType.RUN))
        org.junit.Assert.assertFalse(RouteProximityRanker.matchesSport(BSportType.BIKE, BSportType.RUN))
    }

    @Tst("TST-STB-058.4")
    @Test
    fun testFilterAndRankRoutes_guardsNullIslandAndNonFiniteCoordinatesAndRadius() {
        val validLoc = LatLng(48.137, 11.576)
        val validRoute = createRoute(1L, "Valid", startLat = 48.138, startLng = 11.576)
        val nanRoute = createRoute(2L, "NaN Route", startLat = Double.NaN, startLng = 11.576)
        val nullIslandRoute = createRoute(3L, "Null Island", startLat = 0.0, startLng = 0.0)

        assertTrue(RouteProximityRanker.filterAndRankRoutes(listOf(validRoute), LatLng(0.0, 0.0)).isEmpty())
        assertTrue(RouteProximityRanker.filterAndRankRoutes(listOf(validRoute), LatLng(Double.NaN, 11.5)).isEmpty())
        assertTrue(RouteProximityRanker.filterAndRankRoutes(listOf(validRoute), validLoc, radiusMeters = Float.NaN).isEmpty())
        assertTrue(RouteProximityRanker.filterAndRankRoutes(listOf(validRoute), validLoc, radiusMeters = Float.POSITIVE_INFINITY).isEmpty())
        assertTrue(RouteProximityRanker.filterAndRankRoutes(listOf(validRoute), validLoc, radiusMeters = -10f).isEmpty())

        val filtered = RouteProximityRanker.filterAndRankRoutes(listOf(validRoute, nanRoute, nullIslandRoute), validLoc)
        assertEquals(listOf(1L), filtered.map { it.summary.id })
    }
}

