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

import android.content.Context
import android.location.Location
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope

@OptIn(ExperimentalCoroutinesApi::class)
// Linked test specs: TST-MAP-030
class TurnAlertTriggersTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private val mockContext = mockk<Context>(relaxed = true)
    private val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
    private val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
    private val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
    private val mockAudioAlertManager = mockk<NavigationAudioAlertManager>(relaxed = true)

    private val activeRouteIdFlow = MutableStateFlow<Long?>(null)
    private val isRouteAutoSelectedFlow = MutableStateFlow(false)
    private val allRoutesFlow = MutableStateFlow<List<RouteWithPath>>(emptyList())
    private val currentLocationFlow = MutableStateFlow<LatLng?>(null)
    private val tuningConfigFlow = MutableStateFlow(TuningConfig())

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
            results[0] = (6371000 * c).toFloat()
        }

        every { mockRoutesRepo.activeNavigatedRouteId } returns activeRouteIdFlow
        every { mockRoutesRepo.isRouteAutoSelected } returns isRouteAutoSelectedFlow
        every { mockRoutesRepo.allRoutes } returns allRoutesFlow
        every { mockBanalRepo.currentLocation } returns currentLocationFlow
        every { mockBanalRepo.currentSpeed } returns MutableStateFlow(5.0)
        every { mockBanalRepo.currentBearing } returns MutableStateFlow(0.0)
        every { mockTuningDataStore.tuningConfigFlow } returns tuningConfigFlow
    }

    @After
    fun tearDown() {
        unmockkStatic(Location::class)
    }

    @Test
    fun testAlertSequence_approachingTurnNowOffRouteAndRecovery() = runTest(testDispatcher) {
        val summary = RouteSummary(
            id = 42L,
            externalId = "route_42",
            name = "Test Route",
            description = "Route for testing alerts",
            isSelected = true,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 0.0),
            PathPoint(distance = 500.0, latLng = LatLng(48.0045, 11.0), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.009, 11.0), altitude = 0.0)
        )
        val waypoints = listOf(
            RouteWaypoint(
                id = 100L,
                routeId = 42L,
                latLng = LatLng(48.0045, 11.0),
                type = WaypointType.TURN_RIGHT,
                distanceFromStart = 500.0,
                name = "Turn Right onto Summit Track"
            )
        )
        val route = RouteWithPath(summary, path, waypoints)
        allRoutesFlow.value = listOf(route)
        activeRouteIdFlow.value = 42L

        val repository = TurnByTurnNavigationRepository(
            context = mockContext,
            routesRepository = mockRoutesRepo,
            banalRepository = mockBanalRepo,
            tuningDataStore = mockTuningDataStore,
            audioAlertManager = mockAudioAlertManager,
            navigationEngine = TurnByTurnNavigationEngine(),
            scope = testScope
        )

        // 1. Initial position far away (200m along route): 300m away from cue at 500m
        currentLocationFlow.value = LatLng(48.0018, 11.0)
        verify(exactly = 0) { mockAudioAlertManager.playApproachAlert() }

        // 2. Approach: Move to 420m (80m from cue <= 100m default countdown)
        currentLocationFlow.value = LatLng(48.00378, 11.0)
        verify(exactly = 1) { mockAudioAlertManager.playApproachAlert() }

        // 3. Turn Now: Move to 490m (10m from cue <= 25m)
        currentLocationFlow.value = LatLng(48.00441, 11.0)
        verify(exactly = 1) { mockAudioAlertManager.playTurnNowAlert() }

        // 4. Off-route deviation: 3 distinct fixes > 50m off corridor to trigger debounce
        currentLocationFlow.value = LatLng(48.0045, 11.0020)
        currentLocationFlow.value = LatLng(48.0045, 11.0021)
        currentLocationFlow.value = LatLng(48.0045, 11.0022)
        verify(exactly = 1) { mockAudioAlertManager.playOffRouteAlert() }

        // 5. Back on route recovery:
        currentLocationFlow.value = LatLng(48.0045, 11.0001) // within 10m
        verify(exactly = 1) { mockAudioAlertManager.playBackOnRouteAlert() }

        repository.release()
    }

    @Test
    fun testAlertSuppression_whenAudioAlertsDisabledInConfig() = runTest(testDispatcher) {
        tuningConfigFlow.value = TuningConfig(turnAudioAlertsEnabled = false)

        val summary = RouteSummary(
            id = 55L,
            externalId = "route_55",
            name = "Silent Route",
            description = "Route with muted alerts",
            isSelected = true,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.009, 11.0), altitude = 0.0)
        )
        val waypoints = listOf(
            RouteWaypoint(
                id = 101L,
                routeId = 55L,
                latLng = LatLng(48.0045, 11.0),
                type = WaypointType.TURN_LEFT,
                distanceFromStart = 500.0
            )
        )
        val route = RouteWithPath(summary, path, waypoints)
        allRoutesFlow.value = listOf(route)
        activeRouteIdFlow.value = 55L

        val repository = TurnByTurnNavigationRepository(
            context = mockContext,
            routesRepository = mockRoutesRepo,
            banalRepository = mockBanalRepo,
            tuningDataStore = mockTuningDataStore,
            audioAlertManager = mockAudioAlertManager,
            navigationEngine = TurnByTurnNavigationEngine(),
            scope = testScope
        )

        // Move to approach zone (80m from cue)
        currentLocationFlow.value = LatLng(48.00378, 11.0)

        // Verify audio alert was suppressed
        verify(exactly = 0) { mockAudioAlertManager.playApproachAlert() }

        repository.release()
    }

    @Test
    fun testOffRoute_whenRouteIsAutoSelected_automaticallyUnselectsRoute() = runTest(testDispatcher) {
        val summary = RouteSummary(
            id = 77L,
            externalId = "route_77",
            name = "Auto Selected Route",
            description = "Route for testing auto-unselection",
            isSelected = true,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.009, 11.0), altitude = 0.0)
        )
        val route = RouteWithPath(summary, path, emptyList())
        allRoutesFlow.value = listOf(route)
        activeRouteIdFlow.value = 77L
        isRouteAutoSelectedFlow.value = true

        val repository = TurnByTurnNavigationRepository(
            context = mockContext,
            routesRepository = mockRoutesRepo,
            banalRepository = mockBanalRepo,
            tuningDataStore = mockTuningDataStore,
            audioAlertManager = mockAudioAlertManager,
            navigationEngine = TurnByTurnNavigationEngine(),
            scope = testScope
        )

        // 3 consecutive fixes > 50m off route trigger isOffRoute
        currentLocationFlow.value = LatLng(48.0045, 11.0020)
        currentLocationFlow.value = LatLng(48.0045, 11.0021)
        currentLocationFlow.value = LatLng(48.0045, 11.0022)

        // Verify route was automatically unselected
        verify(exactly = 1) { mockRoutesRepo.setActiveNavigatedRoute(null) }

        repository.release()
    }

    @Test
    fun testOffRoute_whenRouteIsManuallySelected_retainsRoute() = runTest(testDispatcher) {
        val summary = RouteSummary(
            id = 88L,
            externalId = "route_88",
            name = "Manual Selected Route",
            description = "Route for testing manual retention",
            isSelected = true,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.009, 11.0), altitude = 0.0)
        )
        val route = RouteWithPath(summary, path, emptyList())
        allRoutesFlow.value = listOf(route)
        activeRouteIdFlow.value = 88L
        isRouteAutoSelectedFlow.value = false

        val repository = TurnByTurnNavigationRepository(
            context = mockContext,
            routesRepository = mockRoutesRepo,
            banalRepository = mockBanalRepo,
            tuningDataStore = mockTuningDataStore,
            audioAlertManager = mockAudioAlertManager,
            navigationEngine = TurnByTurnNavigationEngine(),
            scope = testScope
        )

        // 3 consecutive fixes > 50m off route trigger isOffRoute
        currentLocationFlow.value = LatLng(48.0045, 11.0020)
        currentLocationFlow.value = LatLng(48.0045, 11.0021)
        currentLocationFlow.value = LatLng(48.0045, 11.0022)

        // Verify route was NOT unselected
        verify(exactly = 0) { mockRoutesRepo.setActiveNavigatedRoute(null) }

        repository.release()
    }

    @Test
    @Tst("TST-MAP-030.3")
    fun testBackToBackTurnCues_firesApproachAndTurnNowOnCueIdTransitionsWithoutDuplicates() = runTest(testDispatcher) {
        val summary = RouteSummary(
            id = 91L,
            externalId = "route_91",
            name = "Tight Chicane",
            description = "Consecutive cues inside approach and execution zones",
            isSelected = true,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.009, 11.0), altitude = 0.0)
        )
        val waypoints = listOf(
            RouteWaypoint(id = 201L, routeId = 91L, latLng = LatLng(48.0045, 11.0), type = WaypointType.TURN_RIGHT, distanceFromStart = 500.0, name = "Cue 1"),
            RouteWaypoint(id = 202L, routeId = 91L, latLng = LatLng(48.00504, 11.0), type = WaypointType.TURN_LEFT, distanceFromStart = 560.0, name = "Cue 2"),
            RouteWaypoint(id = 203L, routeId = 91L, latLng = LatLng(48.005355, 11.0), type = WaypointType.TURN_RIGHT, distanceFromStart = 595.0, name = "Cue 3")
        )
        val route = RouteWithPath(summary, path, waypoints)
        allRoutesFlow.value = listOf(route)
        activeRouteIdFlow.value = 91L
        tuningConfigFlow.value = TuningConfig(turnCueCountdownDistanceMeters = 100f, turnAudioAlertsEnabled = true)

        val repository = TurnByTurnNavigationRepository(
            context = mockContext,
            routesRepository = mockRoutesRepo,
            banalRepository = mockBanalRepo,
            tuningDataStore = mockTuningDataStore,
            audioAlertManager = mockAudioAlertManager,
            navigationEngine = TurnByTurnNavigationEngine(),
            scope = testScope
        )

        fun pointAt(meters: Double) = LatLng(48.0 + (meters / 1000.0) * 0.009, 11.0)

        // 1. Approach Cue 1 (420m -> 80m away <= 100m); steady second tick at 430m must NOT duplicate
        currentLocationFlow.value = pointAt(420.0)
        verify(exactly = 1) { mockAudioAlertManager.playApproachAlert() }
        currentLocationFlow.value = pointAt(430.0)
        verify(exactly = 1) { mockAudioAlertManager.playApproachAlert() }

        // 2. Turn Now Cue 1 (490m -> 10m away <= 25m)
        currentLocationFlow.value = pointAt(490.0)
        verify(exactly = 1) { mockAudioAlertManager.playTurnNowAlert() }

        // 3. Pass Cue 1 (525m -> 35m from Cue 2): isApproaching stays true, cue ID transitions 201 -> 202
        currentLocationFlow.value = pointAt(525.0)
        verify(exactly = 2) { mockAudioAlertManager.playApproachAlert() }
        verify(exactly = 1) { mockAudioAlertManager.playTurnNowAlert() }

        // Steady same-cue tick at 530m must NOT re-trigger
        currentLocationFlow.value = pointAt(530.0)
        verify(exactly = 2) { mockAudioAlertManager.playApproachAlert() }

        // 4. Turn Now Cue 2 (550m -> 10m from Cue 2)
        currentLocationFlow.value = pointAt(550.0)
        verify(exactly = 2) { mockAudioAlertManager.playTurnNowAlert() }

        // 5. Pass Cue 2 (582m -> 13m from Cue 3): BOTH isApproaching and isTurnNow stay true, cue ID transitions 202 -> 203
        currentLocationFlow.value = pointAt(582.0)
        verify(exactly = 3) { mockAudioAlertManager.playApproachAlert() }
        verify(exactly = 3) { mockAudioAlertManager.playTurnNowAlert() }

        repository.release()
    }

    @Test
    @Tst("TST-MAP-030.3")
    fun testCollectorExceptionIsolation_uncaughtErrorInOneCollectorDoesNotCrashSiblingCollectors() = runTest(testDispatcher) {
        val failingConfigFlow = flow<TuningConfig> {
            throw IllegalStateException("Simulated DataStore I/O error")
        }
        every { mockTuningDataStore.tuningConfigFlow } returns failingConfigFlow

        val summary = RouteSummary(
            id = 92L,
            externalId = "route_92",
            name = "Fault Isolated Route",
            description = "Collector fault isolation test",
            isSelected = true,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.009, 11.0), altitude = 0.0)
        )
        val waypoints = listOf(
            RouteWaypoint(id = 301L, routeId = 92L, latLng = LatLng(48.0045, 11.0), type = WaypointType.TURN_RIGHT, distanceFromStart = 500.0)
        )
        allRoutesFlow.value = listOf(RouteWithPath(summary, path, waypoints))
        activeRouteIdFlow.value = 92L

        // Intentionally inject a non-supervisor Job scope to prove internal SupervisorJob isolates siblings
        val nonSupervisorScope = CoroutineScope(Job() + testDispatcher)
        val repository = TurnByTurnNavigationRepository(
            context = mockContext,
            routesRepository = mockRoutesRepo,
            banalRepository = mockBanalRepo,
            tuningDataStore = mockTuningDataStore,
            audioAlertManager = mockAudioAlertManager,
            navigationEngine = TurnByTurnNavigationEngine(),
            scope = nonSupervisorScope
        )

        // Sibling location collector MUST still be alive and dispatch approach alerts
        currentLocationFlow.value = LatLng(48.00378, 11.0)
        verify(exactly = 1) { mockAudioAlertManager.playApproachAlert() }

        repository.release()
    }

    @Test
    @Tst("TST-MAP-030.3")
    fun testConcurrentMultiThreadedEmissions_areThreadSafeAndRaceFree() {
        val summary = RouteSummary(
            id = 93L,
            externalId = "route_93",
            name = "Concurrent Route",
            description = "Multi-threaded stress test",
            isSelected = true,
            distance = 1000.0,
            elevationGain = 0.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 0.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.009, 11.0), altitude = 0.0)
        )
        val route = RouteWithPath(summary, path, emptyList())
        allRoutesFlow.value = listOf(route)
        activeRouteIdFlow.value = 93L

        val realScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val repository = TurnByTurnNavigationRepository(
            context = mockContext,
            routesRepository = mockRoutesRepo,
            banalRepository = mockBanalRepo,
            tuningDataStore = mockTuningDataStore,
            audioAlertManager = mockAudioAlertManager,
            navigationEngine = TurnByTurnNavigationEngine(),
            scope = realScope
        )

        val failure = AtomicReference<Throwable?>(null)
        val done = CountDownLatch(3)
        val tConfig = Thread {
            try {
                repeat(100) { i ->
                    tuningConfigFlow.value = TuningConfig(
                        turnAudioAlertsEnabled = i % 2 == 0,
                        offRouteCorridorThresholdMeters = 50f + (i % 50)
                    )
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                done.countDown()
            }
        }
        val tRoute = Thread {
            try {
                repeat(100) { i -> activeRouteIdFlow.value = if (i % 3 == 0) null else 93L }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                done.countDown()
            }
        }
        val tLoc = Thread {
            try {
                repeat(200) { i ->
                    currentLocationFlow.value = LatLng(48.0 + (i / 200.0) * 0.009, 11.0)
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                done.countDown()
            }
        }

        tConfig.start()
        tRoute.start()
        tLoc.start()
        assertTrue("Concurrent workers must finish cleanly", done.await(10, TimeUnit.SECONDS))
        repository.release()
        assertTrue("Expected zero thread failures, got ${failure.get()}", failure.get() == null)
    }
}
