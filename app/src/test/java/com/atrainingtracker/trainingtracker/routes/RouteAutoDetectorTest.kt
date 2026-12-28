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

package com.atrainingtracker.trainingtracker.routes

import android.location.Location
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying RouteAutoDetector behavior (REQ-MAP-024 / TST-MAP-026 / ATT-1835).
 */
// Linked test specs: TST-MAP-057, TST-UI-249
class RouteAutoDetectorTest {

    private lateinit var detector: RouteAutoDetector

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        detector = RouteAutoDetector()
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun createLocation(lat: Double, lng: Double, bearing: Float = 0f, speed: Float = 5f): Location {
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns lat
        every { loc.longitude } returns lng
        every { loc.bearing } returns bearing
        every { loc.hasBearing() } returns (bearing != 0f)
        every { loc.speed } returns speed
        return loc
    }

    private fun createSampleRoute(
        id: Long = 1L,
        name: String = "River Path",
        points: List<LatLng> = listOf(
            LatLng(48.137154, 11.576124),
            LatLng(48.138000, 11.577000),
            LatLng(48.139000, 11.578000)
        )
    ): RouteWithPath {
        val summary = RouteSummary(
            id = id,
            externalId = "ext_$id",
            name = name,
            description = "Test description",
            isSelected = false,
            distance = 5000.0,
            elevationGain = 50.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val path = points.mapIndexed { idx, latLng ->
            PathPoint(distance = (idx * 50).toDouble(), latLng = latLng, altitude = 500.0)
        }
        return RouteWithPath(summary = summary, path = path)
    }

    @Test
    fun testDetectsRouteNearStartWithMatchingHeading() {
        val route = createSampleRoute()
        // Close to start point (48.137154, 11.576124), heading northeast (~38 degrees)
        val loc = createLocation(48.137160, 11.576130, bearing = 38f)

        val candidate = detector.evaluate(loc, listOf(route), currentlyActiveRouteId = null)

        assertNotNull("Should detect candidate near start point", candidate)
        assertEquals(route.summary.id, candidate?.summary?.id)
    }

    @Test
    fun testIgnoresRouteWhenFarAway() {
        val route = createSampleRoute()
        // Far away location (> 10 km)
        val loc = createLocation(49.000000, 12.000000, bearing = 38f)

        val candidate = detector.evaluate(loc, listOf(route), currentlyActiveRouteId = null)

        assertNull("Should not detect candidate when user is far away", candidate)
    }

    @Test
    fun testIgnoresActiveRoute() {
        val route = createSampleRoute(id = 42L)
        val loc = createLocation(48.137160, 11.576130, bearing = 38f)

        val candidate = detector.evaluate(loc, listOf(route), currentlyActiveRouteId = 42L)

        assertNull("Should not suggest a route that is already active", candidate)
    }

    @Test
    fun testDismissSuppressionPreventsImmediateReDetection() {
        val route = createSampleRoute(id = 100L)
        val loc = createLocation(48.137160, 11.576130, bearing = 38f)

        // Dismiss the route
        detector.dismissRoute(100L)

        val candidate = detector.evaluate(loc, listOf(route), currentlyActiveRouteId = null)
        assertNull("Dismissed route should be suppressed during cooldown", candidate)
    }

    @Test
    fun testEmptyRouteListReturnsNull() {
        val loc = createLocation(48.137160, 11.576130, bearing = 38f)
        val candidate = detector.evaluate(loc, emptyList<RouteWithPath>(), currentlyActiveRouteId = null)
        assertNull(candidate)
    }

    @Test
    fun testEvaluateMatchingRoutes_returnsMultipleCorridorMatchesSortedByProximity() {
        // Route 1 start is closer (~1m away)
        val route1 = createSampleRoute(id = 1L, name = "Close Route", points = listOf(
            LatLng(48.137155, 11.576125),
            LatLng(48.138000, 11.577000)
        ))
        // Route 2 start is slightly farther (~20m away)
        val route2 = createSampleRoute(id = 2L, name = "Farther Route", points = listOf(
            LatLng(48.137300, 11.576200),
            LatLng(48.138100, 11.577100)
        ))
        val loc = createLocation(48.137154, 11.576124, bearing = 38f)

        val matches = detector.evaluateMatchingRoutes(loc, listOf(route2, route1), currentlyActiveRouteId = null)

        assertEquals(2, matches.size)
        assertEquals(1L, matches[0].summary.id)
        assertEquals(2L, matches[1].summary.id)
    }

    @Test
    fun testEvaluateMatchingRoutes_excludesActiveRouteAndDismissedRoute() {
        val activeRoute = createSampleRoute(id = 10L, name = "Active Route")
        val dismissedRoute = createSampleRoute(id = 20L, name = "Dismissed Route")
        val matchingRoute = createSampleRoute(id = 30L, name = "Valid Route")
        val loc = createLocation(48.137160, 11.576130, bearing = 38f)

        detector.dismissRoute(20L)

        val matches = detector.evaluateMatchingRoutes(
            loc,
            listOf(activeRoute, dismissedRoute, matchingRoute),
            currentlyActiveRouteId = 10L
        )

        assertEquals(1, matches.size)
        assertEquals(30L, matches[0].summary.id)
    }

    @Test
    fun testRouteAutoDetector_computeBearingPrimitiveOverload_matchesLatLng() {
        val testPairs = listOf(
            // North
            Pair(LatLng(48.0, 11.0), LatLng(48.01, 11.0)),
            // East
            Pair(LatLng(48.0, 11.0), LatLng(48.0, 11.01)),
            // South
            Pair(LatLng(48.0, 11.0), LatLng(47.99, 11.0)),
            // West
            Pair(LatLng(48.0, 11.0), LatLng(48.0, 10.99)),
            // Northeast
            Pair(LatLng(48.0, 11.0), LatLng(48.01, 11.01)),
            // Northwest
            Pair(LatLng(48.0, 11.0), LatLng(48.01, 10.99)),
            // Southeast
            Pair(LatLng(48.0, 11.0), LatLng(47.99, 11.01)),
            // Southwest
            Pair(LatLng(48.0, 11.0), LatLng(47.99, 10.99))
        )

        for ((p1, p2) in testPairs) {
            val bearingLatLng = RouteAutoDetector.computeBearing(p1, p2)
            val bearingPrimitive = RouteAutoDetector.computeBearing(
                p1.latitude, p1.longitude,
                p2.latitude, p2.longitude
            )
            assertEquals(
                "Bearing mismatch for $p1 -> $p2",
                bearingLatLng,
                bearingPrimitive,
                0.001f
            )
        }
    }

    @Test
    fun testDistanceToSegmentMeters_cosLatSymmetryAt50North_TST_GEO_003() {
        val origin = LatLng(50.0, 9.0)
        val metersPerDegLat = Math.toRadians(1.0) * GeoUtils.EARTH_RADIUS_METERS
        val metersPerDegLng = metersPerDegLat * kotlin.math.cos(Math.toRadians(origin.latitude))
        fun offset(nMeters: Double, eMeters: Double) =
            LatLng(origin.latitude + nMeters / metersPerDegLat, origin.longitude + eMeters / metersPerDegLng)

        val lateralOffset = 40.0
        val ewEnd = offset(0.0, 1000.0)
        val ewPoint = offset(lateralOffset, 500.0)
        val nsEnd = offset(1000.0, 0.0)
        val nsPoint = offset(500.0, lateralOffset)
        val c45 = kotlin.math.cos(Math.toRadians(45.0))
        val diagEnd = offset(1000.0 * c45, 1000.0 * c45)
        val diagPoint = offset(500.0 * c45 + lateralOffset * c45, 500.0 * c45 - lateralOffset * c45)

        val dEw = RouteAutoDetector.distanceToSegmentMeters(ewPoint.latitude, ewPoint.longitude, origin, ewEnd).toDouble()
        val dNs = RouteAutoDetector.distanceToSegmentMeters(nsPoint.latitude, nsPoint.longitude, origin, nsEnd).toDouble()
        val dDiag = RouteAutoDetector.distanceToSegmentMeters(diagPoint.latitude, diagPoint.longitude, origin, diagEnd).toDouble()

        assertEquals(lateralOffset, dEw, 0.2)
        assertEquals(lateralOffset, dNs, 0.2)
        assertEquals(lateralOffset, dDiag, 0.2)
        org.junit.Assert.assertTrue(kotlin.math.abs(dEw - dNs) / lateralOffset < 0.005)
        org.junit.Assert.assertTrue(kotlin.math.abs(dEw - dDiag) / lateralOffset < 0.005)
    }

    @Test
    @Tst("TST-GEO-004.1")
    fun testEvaluateMatchingRoutes_ranksByTrueMinSegmentDistanceNotFirstMatchUnder50m() {
        val userLat = 48.137000
        val userLng = 11.576000
        val degPerMeterLat = 1.0 / 111_000.0

        val routeA = createSampleRoute(
            id = 101L,
            name = "Route A Closer Later Segment",
            points = listOf(
                LatLng(userLat + 35.0 * degPerMeterLat, userLng - 0.005),
                LatLng(userLat + 35.0 * degPerMeterLat, userLng + 0.002),
                LatLng(userLat + 2.0 * degPerMeterLat, userLng + 0.002),
                LatLng(userLat + 2.0 * degPerMeterLat, userLng - 0.002)
            )
        )
        val routeB = createSampleRoute(
            id = 102L,
            name = "Route B Steady 15m",
            points = listOf(
                LatLng(userLat - 15.0 * degPerMeterLat, userLng - 0.005),
                LatLng(userLat - 15.0 * degPerMeterLat, userLng + 0.005)
            )
        )
        val loc = createLocation(userLat, userLng, bearing = 0f, speed = 0f)

        val matches = detector.evaluateMatchingRoutes(loc, listOf(routeB, routeA), currentlyActiveRouteId = null)
        assertEquals(2, matches.size)
        assertEquals("Route A (min dist 2m) must outrank Route B (15m)", 101L, matches[0].summary.id)
        assertEquals(102L, matches[1].summary.id)
    }

    @Test
    @Tst("TST-GEO-004.1")
    fun testDismissals_monotonicClockExpiryPruningAndConcurrencySafety() {
        var nowMs = 10_000L
        val timedDetector = RouteAutoDetector(
            dismissalCooldownMillis = 60_000L,
            clockMillis = { nowMs }
        )
        val route = createSampleRoute(id = 55L)
        val loc = createLocation(48.137160, 11.576130, bearing = 38f)

        timedDetector.dismissRoute(55L)
        assertEquals(1, timedDetector.activeDismissalCount())
        assertNull(timedDetector.evaluate(loc, listOf(route), currentlyActiveRouteId = null))

        nowMs += 60_000L
        val recovered = timedDetector.evaluate(loc, listOf(route), currentlyActiveRouteId = null)
        assertNotNull(recovered)
        assertEquals(0, timedDetector.activeDismissalCount())

        val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val threads = (1..4).map { t ->
            Thread {
                try {
                    for (i in 0 until 100) {
                        timedDetector.dismissRoute((t * 100 + i).toLong(), nowMs + i)
                        timedDetector.evaluateMatchingRoutes(loc, listOf(route), null, nowMs + i)
                    }
                } catch (e: Throwable) {
                    errors.add(e)
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals("Zero concurrency exceptions expected: $errors", 0, errors.size)
    }
}

