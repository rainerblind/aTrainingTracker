/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.routes

import android.location.Location
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.*

class TurnByTurnNavigationEngineTest {

    @Before
    fun setUp() {
        mockkStatic(Location::class)
        every { Location.distanceBetween(any(), any(), any(), any(), any()) } answers {
            val startLat = arg<Double>(0)
            val startLng = arg<Double>(1)
            val endLat = arg<Double>(2)
            val endLng = arg<Double>(3)
            val results = arg<FloatArray>(4)
            val dLat = Math.toRadians(endLat - startLat)
            val dLng = Math.toRadians(endLng - startLng)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                    cos(Math.toRadians(startLat)) * cos(Math.toRadians(endLat)) *
                    sin(dLng / 2) * sin(dLng / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            val dist = (6371000 * c).toFloat()
            results[0] = dist
        }
    }

    @After
    fun tearDown() {
        unmockkStatic(Location::class)
    }

    private fun createLocation(lat: Double, lng: Double): Location {
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns lat
        every { loc.longitude } returns lng
        return loc
    }

    @Test
    fun testNavigationLifecycle_approachingTurnNowAndPassed() {
        val summary = RouteSummary(
            id = 10L,
            externalId = "route_10",
            name = "Alpine Pass",
            description = "Test alpine route",
            isSelected = false,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        // Straight 1000m path north
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(47.000, 11.000), altitude = 0.0),
            PathPoint(distance = 555.0, latLng = LatLng(47.005, 11.000), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(47.009, 11.000), altitude = 0.0)
        )
        val waypoints = listOf(
            RouteWaypoint(
                id = 1L,
                routeId = 10L,
                latLng = LatLng(47.005, 11.000),
                type = WaypointType.TURN_RIGHT,
                distanceFromStart = 555.0,
                name = "Turn Right onto Pass Road"
            )
        )
        val route = RouteWithPath(summary, path, waypoints)

        val engine = TurnByTurnNavigationEngine()
        engine.setActiveRoute(route)

        val config = TuningConfig(
            turnCueCountdownDistanceMeters = 150f,
            offRouteCorridorThresholdMeters = 50f
        )

        // 1. Initial position at 200m: Not approaching (555 - 200 = 355m > 150m)
        val loc1 = createLocation(47.0018, 11.000)
        val state1 = engine.onLocationChanged(loc1, config)
        assertNotNull(state1.upcomingCue)
        assertEquals(TurnDirection.RIGHT, state1.upcomingCue?.direction)
        assertFalse("Should not be approaching at > 150m", state1.isApproaching)
        assertFalse("Should not be turn now at > 25m", state1.isTurnNow)
        assertFalse("Should be on route", state1.isOffRoute)

        // 2. Approaching at 450m: (555 - 450 = 105m <= 150m)
        val loc2 = createLocation(47.00405, 11.000)
        val state2 = engine.onLocationChanged(loc2, config)
        assertTrue("Should be approaching at 105m", state2.isApproaching)
        assertFalse("Should not be turn now at 105m", state2.isTurnNow)

        // 3. Turn now at 540m: (555 - 540 = 15m <= 25m)
        val loc3 = createLocation(47.00486, 11.000)
        val state3 = engine.onLocationChanged(loc3, config)
        assertTrue("Should be approaching", state3.isApproaching)
        assertTrue("Should be turn now at 15m", state3.isTurnNow)

        // 4. Passed at 585m (> 555 + 20m)
        val loc4 = createLocation(47.0053, 11.000)
        val state4 = engine.onLocationChanged(loc4, config)
        assertNull("Upcoming cue should be null after passing all cues", state4.upcomingCue)
        assertEquals(1, state4.passedCuesCount)
    }

    @Test
    fun testOffRouteCorridorEvaluation_3FixDebounceAndRecovery() {
        val summary = RouteSummary(
            id = 20L,
            externalId = "route_20",
            name = "Corridor Test",
            description = "Test corridor route",
            isSelected = false,
            distance = 1110.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(47.000, 11.000), altitude = 0.0),
            PathPoint(distance = 1110.0, latLng = LatLng(47.010, 11.000), altitude = 0.0)
        )
        val route = RouteWithPath(summary, path, emptyList())

        val engine = TurnByTurnNavigationEngine()
        engine.setActiveRoute(route)

        val config = TuningConfig(offRouteCorridorThresholdMeters = 50f)

        // Deviate ~80m east (lng = 11.001 at 47 deg latitude is ~75m)
        val offLoc = createLocation(47.005, 11.0011)

        // Fix 1: cross-track > 50m, but debounced (needs 3 consecutive fixes)
        val s1 = engine.onLocationChanged(offLoc, config)
        assertFalse("Should not trigger off route on 1st fix", s1.isOffRoute)

        // Fix 2:
        val s2 = engine.onLocationChanged(offLoc, config)
        assertFalse("Should not trigger off route on 2nd fix", s2.isOffRoute)

        // Fix 3: Triggers off-route
        val s3 = engine.onLocationChanged(offLoc, config)
        assertTrue("Should trigger off route on 3rd consecutive fix", s3.isOffRoute)

        // Recovery: Move back on route (cross-track <= 30m)
        val onLoc = createLocation(47.005, 11.0001)
        val s4 = engine.onLocationChanged(onLoc, config)
        assertFalse("Should recover when back on route", s4.isOffRoute)
    }

    @Test
    fun testTurnCueCountdownDistance_customTuningThresholdDynamic() {
        val summary = RouteSummary(
            id = 30L,
            externalId = "route_30",
            name = "Countdown Test",
            description = "Test countdown threshold",
            isSelected = false,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(47.000, 11.000), altitude = 0.0),
            PathPoint(distance = 555.0, latLng = LatLng(47.005, 11.000), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(47.009, 11.000), altitude = 0.0)
        )
        val waypoints = listOf(
            RouteWaypoint(
                id = 2L,
                routeId = 30L,
                latLng = LatLng(47.005, 11.000),
                type = WaypointType.TURN_LEFT,
                distanceFromStart = 555.0,
                name = "Turn Left"
            )
        )
        val route = RouteWithPath(summary, path, waypoints)
        val engine = TurnByTurnNavigationEngine()
        engine.setActiveRoute(route)

        // Location at 450m: distance to cue is 105m
        val loc = createLocation(47.00405, 11.000)

        // 1. With threshold set to 50m, 105m > 50m -> isApproaching must be false
        val tightConfig = TuningConfig(turnCueCountdownDistanceMeters = 50f)
        val stateTight = engine.onLocationChanged(loc, tightConfig)
        assertEquals(105.0, stateTight.distanceToNextCueMeters, 1.0)
        assertFalse("105m > 50m threshold -> should not be approaching", stateTight.isApproaching)

        // 2. With threshold set to 200m, 105m <= 200m -> isApproaching must be true
        val earlyConfig = TuningConfig(turnCueCountdownDistanceMeters = 200f)
        val stateEarly = engine.onLocationChanged(loc, earlyConfig)
        assertEquals(105.0, stateEarly.distanceToNextCueMeters, 1.0)
        assertTrue("105m <= 200m threshold -> should be approaching", stateEarly.isApproaching)
    }

    @Test
    @Tst("TST-MAP-030.2")
    fun testWindowedProjection_outAndBackRoutePreventsReturnLegJumpsAndSingleGlitchNonPoisoning() {
        val summary = RouteSummary(
            id = 40L,
            externalId = "route_40",
            name = "Out and Back",
            description = "Overlapping out-and-back test route",
            isSelected = false,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        // 10 outbound segments North (0..500m, seg 0..9) and 10 overlapping return segments South (500..1000m, seg 10..19)
        // Return leg shifted 2m East so global search at +1.5m East would jump to return leg if unwindowed
        val path = mutableListOf<PathPoint>()
        for (i in 0..10) {
            path.add(PathPoint(distance = i * 50.0, latLng = LatLng(47.0 + i * 0.00045, 11.0), altitude = 0.0))
        }
        for (i in 1..10) {
            val northIdx = 10 - i
            path.add(
                PathPoint(
                    distance = 500.0 + i * 50.0,
                    latLng = LatLng(47.0 + northIdx * 0.00045, 11.00003),
                    altitude = 0.0
                )
            )
        }
        val waypoints = listOf(
            RouteWaypoint(id = 1L, routeId = 40L, latLng = path[5].latLng, type = WaypointType.TURN_RIGHT, distanceFromStart = 250.0, name = "Outbound Cue"),
            RouteWaypoint(id = 2L, routeId = 40L, latLng = path[10].latLng, type = WaypointType.TURN_LEFT, distanceFromStart = 500.0, name = "Turnaround"),
            RouteWaypoint(id = 3L, routeId = 40L, latLng = path[15].latLng, type = WaypointType.TURN_RIGHT, distanceFromStart = 750.0, name = "Return Cue")
        )
        val route = RouteWithPath(summary, path, waypoints)
        val engine = TurnByTurnNavigationEngine()
        engine.setActiveRoute(route)
        val config = TuningConfig(offRouteCorridorThresholdMeters = 50f)

        // Start on outbound segment 2 (100m)
        val s1 = engine.onLocationChanged(LatLng(47.0 + 2 * 0.00045, 11.0), config)
        assertEquals(1L, s1.upcomingCue?.id)
        assertTrue("Initial segment should be on outbound leg", (engine.currentSegmentIndex ?: -1) < 10)

        // Move to 150m biased toward return leg (lng=11.00003): windowed projection MUST stay on outbound leg!
        val s2 = engine.onLocationChanged(LatLng(47.0 + 3 * 0.00045, 11.00003), config)
        assertEquals("Windowed projection must not jump to return leg", 1L, s2.upcomingCue?.id)
        assertTrue("Segment must remain on outbound leg", (engine.currentSegmentIndex ?: 99) < 10)

        // Inject 1 isolated GPS glitch ~85m East (> 50m corridor): must not trigger off-route or poison lastSegmentIndex
        val sGlitch = engine.onLocationChanged(LatLng(47.0 + 3 * 0.00045, 11.0012), config)
        assertFalse("Single glitch must not trigger off-route", sGlitch.isOffRoute)
        assertTrue("Single glitch must not poison lastSegmentIndex onto return leg", (engine.currentSegmentIndex ?: 99) < 10)

        // Advance smoothly through turnaround onto return leg
        for (i in 4..14) {
            engine.onLocationChanged(path[i].latLng, config)
        }
        val sReturn = engine.onLocationChanged(path[14].latLng, config)
        assertEquals("Return leg should target Return Cue", 3L, sReturn.upcomingCue?.id)
        assertTrue("Return leg segment index should be >= 10", (engine.currentSegmentIndex ?: -1) >= 10)

        // Switching route resets lastSegmentIndex
        engine.setActiveRoute(null)
        assertNull("Clearing route must reset lastSegmentIndex", engine.currentSegmentIndex)
    }

    @Test
    @Tst("TST-MAP-030.2")
    fun testWindowedProjection_offRouteRejoinAndClosedLoopLap2Restart() {
        val summary = RouteSummary(
            id = 41L,
            externalId = "route_41",
            name = "Closed Loop",
            description = "Square 1000m closed loop",
            isSelected = false,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        // Closed square loop: 5 segments (50m each) per side = 20 segments total
        val dLatStep = 50.0 / 111139.0
        val dLngStep = 50.0 / (111139.0 * cos(Math.toRadians(47.0)))
        val path = mutableListOf<PathPoint>()
        var dist = 0.0
        for (i in 0..5) {
            path.add(PathPoint(distance = dist, latLng = LatLng(47.0 + i * dLatStep, 11.0), altitude = 0.0))
            dist += 50.0
        }
        for (i in 1..5) {
            path.add(PathPoint(distance = dist, latLng = LatLng(47.0 + 5 * dLatStep, 11.0 + i * dLngStep), altitude = 0.0))
            dist += 50.0
        }
        for (i in 1..5) {
            path.add(PathPoint(distance = dist, latLng = LatLng(47.0 + (5 - i) * dLatStep, 11.0 + 5 * dLngStep), altitude = 0.0))
            dist += 50.0
        }
        for (i in 1..5) {
            path.add(PathPoint(distance = dist, latLng = LatLng(47.0, 11.0 + (5 - i) * dLngStep), altitude = 0.0))
            dist += 50.0
        }
        val waypoints = listOf(
            RouteWaypoint(id = 11L, routeId = 41L, latLng = path[5].latLng, type = WaypointType.TURN_RIGHT, distanceFromStart = 250.0, name = "Corner 1"),
            RouteWaypoint(id = 12L, routeId = 41L, latLng = path[15].latLng, type = WaypointType.TURN_RIGHT, distanceFromStart = 750.0, name = "Corner 3")
        )
        val route = RouteWithPath(summary, path, waypoints)
        val engine = TurnByTurnNavigationEngine()
        engine.setActiveRoute(route)
        val config = TuningConfig(offRouteCorridorThresholdMeters = 50f)

        // Complete Lap 1 around the loop to the final segment (seg 19)
        for (i in 0 until path.size) {
            engine.onLocationChanged(path[i].latLng, config)
        }
        assertTrue("End of Lap 1 should be near last segment", (engine.currentSegmentIndex ?: -1) >= 18)

        // Start Lap 2 past corridor distance from start/finish (> 50m north along side 1)
        val lap2State = engine.onLocationChanged(path[2].latLng, config)
        assertFalse("Lap 2 restart along Side 1 must stay on-route", lap2State.isOffRoute)
        assertTrue("Lap 2 restart must recover lastSegmentIndex onto Side 1", (engine.currentSegmentIndex ?: 99) <= 2)
        assertEquals("Lap 2 should target Corner 1 again", 11L, lap2State.upcomingCue?.id)

        // Depart off-route (3 fixes > 50m West) and rejoin far ahead on Side 3 (seg ~14)
        val offLoc = LatLng(47.0 + 2 * dLatStep, 11.0 - 2.0 * dLngStep)
        engine.onLocationChanged(offLoc, config)
        engine.onLocationChanged(offLoc, config)
        val offState = engine.onLocationChanged(offLoc, config)
        assertTrue("3 fixes outside corridor must trigger off-route", offState.isOffRoute)
        assertNull("Entering off-route must clear lastSegmentIndex for global rejoin", engine.currentSegmentIndex)

        val rejoinState = engine.onLocationChanged(path[14].latLng, config)
        assertFalse("Rejoining inside recovery hysteresis must clear off-route", rejoinState.isOffRoute)
        assertTrue("Rejoin must lock onto Side 3 segment", (engine.currentSegmentIndex ?: -1) in 13..15)
    }

    @Test
    @Tst("TST-MAP-030.2")
    fun testScaledOffRouteRecoveryHysteresis_wideAndNarrowCorridorsAndIsolatedGlitchReset() {
        val summary = RouteSummary(
            id = 42L,
            externalId = "route_42",
            name = "Hysteresis Test",
            description = "Scaled hysteresis test route",
            isSelected = false,
            distance = 1110.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(47.000, 11.000), altitude = 0.0),
            PathPoint(distance = 1110.0, latLng = LatLng(47.010, 11.000), altitude = 0.0)
        )
        val route = RouteWithPath(summary, path, emptyList())
        val metersPerLng = 111139.0 * cos(Math.toRadians(47.005))
        fun eastBy(meters: Double) = LatLng(47.005, 11.000 + meters / metersPerLng)

        // 1. Wide corridor (100m threshold -> 60m scaled recovery)
        val wideEngine = TurnByTurnNavigationEngine().apply { setActiveRoute(route) }
        val wideConfig = TuningConfig(offRouteCorridorThresholdMeters = 100f)

        // Isolated glitches separated by in-corridor fixes at 75m (60m < 75m <= 100m) must NOT accumulate!
        assertFalse(wideEngine.onLocationChanged(eastBy(115.0), wideConfig).isOffRoute)
        assertFalse(wideEngine.onLocationChanged(eastBy(75.0), wideConfig).isOffRoute)
        assertFalse(wideEngine.onLocationChanged(eastBy(115.0), wideConfig).isOffRoute)
        assertFalse(wideEngine.onLocationChanged(eastBy(75.0), wideConfig).isOffRoute)
        assertFalse("Isolated glitches separated by in-corridor fixes must never trigger off-route",
            wideEngine.onLocationChanged(eastBy(115.0), wideConfig).isOffRoute)

        // Genuine departure: 3 consecutive fixes > 100m
        assertFalse(wideEngine.onLocationChanged(eastBy(115.0), wideConfig).isOffRoute)
        assertTrue(wideEngine.onLocationChanged(eastBy(115.0), wideConfig).isOffRoute)

        // Inside hysteresis deadband (75m > 60m) remains off-route; inside scaled recovery (55m <= 60m) recovers!
        assertTrue("75m (> 60m scaled recovery) must hold off-route hysteresis",
            wideEngine.onLocationChanged(eastBy(75.0), wideConfig).isOffRoute)
        assertFalse("55m (<= 60m scaled recovery) must recover even though > legacy 30m",
            wideEngine.onLocationChanged(eastBy(55.0), wideConfig).isOffRoute)

        // 2. Narrow corridor (20m threshold -> 12m scaled recovery)
        val narrowEngine = TurnByTurnNavigationEngine().apply { setActiveRoute(route) }
        val narrowConfig = TuningConfig(offRouteCorridorThresholdMeters = 20f)
        narrowEngine.onLocationChanged(eastBy(25.0), narrowConfig)
        narrowEngine.onLocationChanged(eastBy(25.0), narrowConfig)
        assertTrue(narrowEngine.onLocationChanged(eastBy(25.0), narrowConfig).isOffRoute)
        assertTrue("15m (> 12m scaled recovery) must preserve hysteresis below legacy 30m",
            narrowEngine.onLocationChanged(eastBy(15.0), narrowConfig).isOffRoute)
        assertFalse("8m (<= 12m scaled recovery) must recover",
            narrowEngine.onLocationChanged(eastBy(8.0), narrowConfig).isOffRoute)
    }

    @Test
    @Tst("TST-MAP-030.2")
    fun testSafeDistanceClamping_negativeNaNAndNonFiniteInputsDoNotThrow() {
        val summary = RouteSummary(
            id = 43L,
            externalId = "route_43",
            name = "Corrupt Distances",
            description = "Non-finite distance safety",
            isSelected = false,
            distance = 0.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        val corruptPaths = listOf(
            listOf(
                PathPoint(distance = 0.0, latLng = LatLng(47.0, 11.0), altitude = 0.0),
                PathPoint(distance = -5.0, latLng = LatLng(47.005, 11.0), altitude = 0.0)
            ),
            listOf(
                PathPoint(distance = Double.NaN, latLng = LatLng(47.0, 11.0), altitude = 0.0),
                PathPoint(distance = Double.NaN, latLng = LatLng(47.005, 11.0), altitude = 0.0)
            ),
            listOf(
                PathPoint(distance = 0.0, latLng = LatLng(47.0, 11.0), altitude = 0.0),
                PathPoint(distance = Double.POSITIVE_INFINITY, latLng = LatLng(47.005, 11.0), altitude = 0.0)
            )
        )
        val badConfig = TuningConfig(
            offRouteCorridorThresholdMeters = Float.NaN,
            turnCueCountdownDistanceMeters = Float.NaN
        )

        corruptPaths.forEach { path ->
            val engine = TurnByTurnNavigationEngine()
            engine.setActiveRoute(RouteWithPath(summary, path, emptyList()))
            val state = engine.onLocationChanged(LatLng(47.002, 11.0), badConfig)
            assertTrue("crossTrackDistanceMeters must be finite", state.crossTrackDistanceMeters.isFinite())
            val nanLocState = engine.onLocationChanged(Double.NaN, 11.0, badConfig)
            assertEquals(state, nanLocState)
        }
    }
}
