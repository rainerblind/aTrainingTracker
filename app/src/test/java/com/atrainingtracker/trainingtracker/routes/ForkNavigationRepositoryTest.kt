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

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ForkNavigationRepositoryTest {

    private lateinit var mockRoutesRepo: RoutesRepository
    private lateinit var allRoutesFlow: MutableStateFlow<List<RouteWithPath>>
    private lateinit var activeNavRouteIdFlow: MutableStateFlow<Long?>
    private lateinit var repository: ForkNavigationRepository

    private fun pt(lat: Double, lng: Double, dist: Double = 0.0) =
        PathPoint(dist, LatLng(lat, lng), 400.0)

    private fun dummySummary(
        id: Long,
        name: String,
        dist: Double = 10000.0,
        elev: Double = 150.0,
        isSelected: Boolean = true
    ) = RouteSummary(
        id = id,
        externalId = "ext_$id",
        name = name,
        description = "",
        distance = dist,
        elevationGain = elev,
        bSportType = BSportType.BIKE,
        isSelected = isSelected,
        source = RouteSource.LOCAL_GPX
    )

    private lateinit var route1: RouteWithPath
    private lateinit var route2: RouteWithPath

    @Before
    fun setUp() {
        mockRoutesRepo = mockk(relaxed = true)
        allRoutesFlow = MutableStateFlow(emptyList())
        activeNavRouteIdFlow = MutableStateFlow(null)

        every { mockRoutesRepo.allRoutes } returns allRoutesFlow
        every { mockRoutesRepo.activeNavigatedRouteId } returns activeNavRouteIdFlow

        // Route 1 (turns Left/West at ~1000m) and Route 2 (turns Right/East at ~1000m)
        val sharedPoints = listOf(
            pt(48.5000, 9.0000, 0.0),
            pt(48.5045, 9.0000, 500.0),
            pt(48.5090, 9.0000, 1000.0)
        )
        val route1Path = sharedPoints + listOf(
            pt(48.5120, 8.9950, 1500.0),
            pt(48.5150, 8.9900, 2000.0)
        )
        val route2Path = sharedPoints + listOf(
            pt(48.5120, 9.0050, 1500.0),
            pt(48.5150, 9.0100, 2000.0)
        )
        route1 = RouteWithPath(dummySummary(1L, "Left Route", 38000.0, 420.0), route1Path)
        route2 = RouteWithPath(dummySummary(2L, "Right Route", 65000.0, 680.0), route2Path)

        allRoutesFlow.value = listOf(route1, route2)

        repository = ForkNavigationRepository(mockRoutesRepo)
    }

    @After
    fun tearDown() {
        repository.cancelScope()
    }

    @Test
    fun onLocationChanged_approachingFork_triggersAlertState() {
        // Approaching fork (at 800m, fork is at 1000m -> ~200m away)
        val pos = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(pos)

        val state = repository.forkDecisionState.value
        assertNotNull(state)
        assertEquals(2, state?.branches?.size)
    }

    @Test
    fun onLocationChanged_pastForkOnBranchA_autoBindsRouteA() {
        // First approach fork to trigger alert
        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach)
        assertNotNull(repository.forkDecisionState.value)

        // Now move > 50m down branch 1 (48.5120, 8.9950 is ~500m past fork on route 1, far from route 2)
        val posBranch1 = LatLng(48.5120, 8.9950)
        repository.onLocationChanged(posBranch1)

        // Verifies auto-binding of route 1 with isAutoSelected = true
        verify { mockRoutesRepo.setActiveNavigatedRoute(1L, isAutoSelected = true) }
        assertNull(repository.forkDecisionState.value)
    }

    @Test
    fun onLocationChanged_pastForkOnBranchA_whenAutoFollowDisabled_suppressesAutoBindAndDismissesAlert() {
        repository.autoFollowUniqueRouteEnabled = false

        // First approach fork to trigger alert
        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach)
        assertNotNull(repository.forkDecisionState.value)

        // Move > 50m down branch 1
        val posBranch1 = LatLng(48.5120, 8.9950)
        repository.onLocationChanged(posBranch1)

        // Verifies auto-binding was SUPPRESSED (zero invocations)
        verify(exactly = 0) { mockRoutesRepo.setActiveNavigatedRoute(any()) }
        // Verifies alert was dismissed cleanly
        assertNull(repository.forkDecisionState.value)
    }

    @Test
    fun selectRouteManually_whenAutoFollowDisabled_stillBindsRouteImmediately() {
        repository.autoFollowUniqueRouteEnabled = false

        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach)
        assertNotNull(repository.forkDecisionState.value)

        repository.selectRouteManually(2L)

        // Verifies manual selection of route 2 with isAutoSelected = false
        verify { mockRoutesRepo.setActiveNavigatedRoute(2L, isAutoSelected = false) }
        assertNull(repository.forkDecisionState.value)
    }

    @Test
    fun onLocationChanged_deviatesFromBoth_dismissesPrompt() {
        // Approach fork
        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach)
        assertNotNull(repository.forkDecisionState.value)

        // Athlete turns completely off route (e.g. 500m West at latitude 48.5072)
        val posDeviate = LatLng(48.5072, 8.9900)
        repository.onLocationChanged(posDeviate)

        assertNull(repository.forkDecisionState.value)
    }

    @Test
    fun selectRouteManually_bindsRouteImmediatelyAndClearsState() {
        // Approach fork
        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach)
        assertNotNull(repository.forkDecisionState.value)

        repository.selectRouteManually(2L)

        verify { mockRoutesRepo.setActiveNavigatedRoute(2L) }
        assertNull(repository.forkDecisionState.value)
    }

    @Test
    fun dismissPrompt_clearsAlertWithoutBinding() {
        // Approach fork
        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach)
        assertNotNull(repository.forkDecisionState.value)

        repository.dismissPrompt()

        assertNull(repository.forkDecisionState.value)
    }

    /**
     * TST-MAP-040.3: Quiescent candidate evaluation throttling (< 3000ms AND < 20m displacement).
     */
    @Test
    fun onLocationChanged_quiescentThrottling_skipsEvaluationWhenUnderTimeAndDistanceThresholds() {
        // Initial quiescent fix at start of corridor (no fork within 300m)
        val pos1 = LatLng(48.5000, 9.0000)
        repository.onLocationChanged(pos1, currentTimeMs = 10000L)
        assertNull(repository.forkDecisionState.value)

        // Small displacement (~10m North) 1 second later (< 3000ms AND < 20m)
        // Even if approaching position was reached, throttling would skip it
        val posSmallMove = LatLng(48.50009, 9.0000)
        repository.onLocationChanged(posSmallMove, currentTimeMs = 11000L)
        assertNull(repository.forkDecisionState.value)

        // Elapsed time >= 3000ms (even with small move): evaluation MUST trigger
        val posTimeTrigger = LatLng(48.50010, 9.0000)
        repository.onLocationChanged(posTimeTrigger, currentTimeMs = 13500L)
        assertNull(repository.forkDecisionState.value)

        // Distance delta >= 20m within 1000ms: evaluation MUST trigger
        // Moving ~35m North (0.0003 deg lat ~ 33.3m)
        val posDistanceTrigger = LatLng(48.50045, 9.0000)
        repository.onLocationChanged(posDistanceTrigger, currentTimeMs = 14000L)
        assertNull(repository.forkDecisionState.value)
    }

    /**
     * TST-MAP-040.4: Active alert responsiveness (unthrottled 1 Hz during active fork prompt).
     */
    @Test
    fun onLocationChanged_activeAlert_evaluatesEveryFixWithoutThrottling() {
        // Trigger active fork alert (fork is at 1000m, athlete at 800m -> ~200m remaining)
        val posApproach1 = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach1, currentTimeMs = 20000L)
        val state1 = repository.forkDecisionState.value
        assertNotNull(state1)
        val dist1 = state1!!.distanceToForkMeters

        // Rider moves ~16.6m North after 1000ms (both < 3000ms AND < 20m)
        // In quiescent mode this would be skipped, but active alert must NOT throttle
        // and distance countdown updates past the 10m sample step
        val posApproach2 = LatLng(48.50735, 9.0000)
        repository.onLocationChanged(posApproach2, currentTimeMs = 21000L)
        val state2 = repository.forkDecisionState.value
        assertNotNull(state2)
        val dist2 = state2!!.distanceToForkMeters

        // Distance must have counted down (~10-20m closer)
        assertTrue("Expected dist2 ($dist2) < dist1 ($dist1)", dist2 < dist1)
    }

    /**
     * TST-MAP-043: Quiescent short-circuit and alert dismissal when < 2 routes selected (REQ-MAP-041).
     */
    @Test
    fun onLocationChanged_fewerThanTwoSelectedRoutes_skipsEvaluationAndClearsAlert() {
        // Case A: 0 routes selected
        val unselected1 = route1.copy(summary = route1.summary.copy(isSelected = false))
        val unselected2 = route2.copy(summary = route2.summary.copy(isSelected = false))
        allRoutesFlow.value = listOf(unselected1, unselected2)

        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach)
        assertNull(repository.forkDecisionState.value)

        // Case B: Exactly 1 route selected
        allRoutesFlow.value = listOf(route1, unselected2) // route1 isSelected = true, unselected2 isSelected = false
        repository.onLocationChanged(posApproach)
        assertNull(repository.forkDecisionState.value)

        // Case C: Active alert dismissed when selected routes drop below 2
        allRoutesFlow.value = listOf(route1, route2) // Both selected
        repository.onLocationChanged(posApproach)
        assertNotNull(repository.forkDecisionState.value)

        // User unselects route2
        allRoutesFlow.value = listOf(route1, unselected2)
        repository.onLocationChanged(posApproach)
        assertNull("Alert state must be cleared when selected routes drop below 2", repository.forkDecisionState.value)
    }

    /**
     * TST-MAP-043: Unselected routes are excluded from fork candidate matching (REQ-MAP-041).
     */
    @Test
    fun onLocationChanged_twoSelectedRoutesWithUnselectedCompetitor_onlyConsidersSelectedRoutes() {
        // Route 3 shares corridor and turns straight North at 1000m, but is UNSELECTED
        val sharedPoints = listOf(
            pt(48.5000, 9.0000, 0.0),
            pt(48.5045, 9.0000, 500.0),
            pt(48.5090, 9.0000, 1000.0)
        )
        val route3Path = sharedPoints + listOf(
            pt(48.5150, 9.0000, 1500.0),
            pt(48.5200, 9.0000, 2000.0)
        )
        val route3Unselected = RouteWithPath(dummySummary(3L, "Straight Route", isSelected = false), route3Path)

        allRoutesFlow.value = listOf(route1, route2, route3Unselected)

        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach)

        val state = repository.forkDecisionState.value
        assertNotNull(state)
        assertEquals(2, state?.branches?.size)
        assertTrue(state?.branches?.any { it.routeId == 1L } == true)
        assertTrue(state?.branches?.any { it.routeId == 2L } == true)
        assertTrue("Unselected Route 3 must not appear in fork decision branches", state?.branches?.none { it.routeId == 3L } == true)
    }

    @Test
    @Tst("TST-MAP-086.3")
    fun dismissPrompt_suppressesOnlyCurrentForkAndResetsAfterLeavingOrNextFork() {
        val posFork1 = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posFork1, currentTimeMs = 10_000L)
        assertNotNull(repository.forkDecisionState.value)

        // Dismiss Fork 1 -> remains suppressed while still approaching Fork 1
        repository.dismissPrompt()
        assertNull(repository.forkDecisionState.value)

        repository.onLocationChanged(LatLng(48.5074, 9.0000), currentTimeMs = 15_000L)
        assertNull("Same dismissed fork must stay suppressed", repository.forkDecisionState.value)

        // Move off-corridor so athlete leaves Fork 1 -> dismissal resets automatically
        repository.onLocationChanged(LatLng(48.5000, 9.0000), currentTimeMs = 20_000L)
        assertNull(repository.forkDecisionState.value)

        // Re-approaching a fork later alerts again
        repository.onLocationChanged(posFork1, currentTimeMs = 25_000L)
        assertNotNull("Fork alerts must re-enable after leaving the dismissed fork", repository.forkDecisionState.value)
    }

    @Test
    @Tst("TST-MAP-086.3")
    fun dismissPrompt_resetsWhenApproachingDistinctSecondFork() {
        val posFork1 = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posFork1, currentTimeMs = 10_000L)
        assertNotNull(repository.forkDecisionState.value)
        repository.dismissPrompt()
        assertNull(repository.forkDecisionState.value)

        // Define a second distinct fork 3 km north on routes 3 & 4
        val shared2 = listOf(
            pt(48.5300, 9.0000, 0.0),
            pt(48.5345, 9.0000, 500.0),
            pt(48.5390, 9.0000, 1000.0)
        )
        val route3 = RouteWithPath(
            dummySummary(3L, "North Left", 20000.0, 200.0),
            shared2 + listOf(pt(48.5420, 8.9950, 1500.0), pt(48.5450, 8.9900, 2000.0))
        )
        val route4 = RouteWithPath(
            dummySummary(4L, "North Right", 25000.0, 300.0),
            shared2 + listOf(pt(48.5420, 9.0050, 1500.0), pt(48.5450, 9.0100, 2000.0))
        )
        allRoutesFlow.value = listOf(route1, route2, route3, route4)

        repository.onLocationChanged(LatLng(48.5372, 9.0000), currentTimeMs = 20_000L)
        val state = repository.forkDecisionState.value
        assertNotNull("Distinct Fork 2 must alert even if Fork 1 was dismissed", state)
        assertTrue(state!!.branches.any { it.routeId == 3L })
        assertTrue(state.branches.any { it.routeId == 4L })
    }

    @Test
    @Tst("TST-MAP-086.3")
    @OptIn(ExperimentalCoroutinesApi::class)
    fun currentLocationCollector_wiresSportAndRecentHistoryAndResetsOnSessionTrackTransition() = runTest {
        val mockBanal = mockk<BANALServiceRepository>(relaxed = true)
        val locationFlow = MutableStateFlow<LatLng?>(null)
        val trackFlow = MutableStateFlow<List<LatLng>>(emptyList())
        val sportFlow = MutableStateFlow(BSportType.RUN)
        every { mockBanal.currentLocation } returns locationFlow
        every { mockBanal.currentTrack } returns trackFlow
        every { mockBanal.bSportType } returns sportFlow

        val monoClock = AtomicLong(10_000L)
        val liveRepo = ForkNavigationRepository(
            routesRepository = mockRoutesRepo,
            banalRepository = mockBanal,
            clockProvider = { monoClock.addAndGet(5_000L) },
            scope = backgroundScope
        )
        runCurrent()

        // 1. Active sport is RUN while selected routes are BIKE -> sport pre-filter rejects them!
        val approachPos = LatLng(48.5072, 9.0000)
        locationFlow.value = approachPos
        runCurrent()
        assertNull("Sport-type pre-filter must exclude BIKE routes during RUN", liveRepo.forkDecisionState.value)

        // 2. Switch to BIKE with a long track starting 5 km off-corridor then joining corridor for ~400 m
        sportFlow.value = BSportType.BIKE
        trackFlow.value = listOf(
            LatLng(48.4500, 8.9500), // 5+ km away off-corridor
            LatLng(48.5036, 9.0000), // ~400 m before approachPos on corridor
            LatLng(48.5054, 9.0000),
            approachPos
        )
        locationFlow.value = LatLng(48.5073, 9.0000)
        runCurrent()
        assertNotNull("Trailing ~350 m recentHistory must allow mid-ride join on matching sport", liveRepo.forkDecisionState.value)

        // 3. Dismiss fork, then clear currentTrack (workout ended -> new session) -> dismissal resets
        liveRepo.dismissPrompt()
        assertNull(liveRepo.forkDecisionState.value)

        trackFlow.value = emptyList()
        runCurrent()

        locationFlow.value = LatLng(48.5072, 9.0000)
        runCurrent()
        assertNotNull("Session track reset must clear prior fork dismissal", liveRepo.forkDecisionState.value)
    }

    @Test
    @Tst("TST-MAP-086.3")
    fun monotonicThrottle_survivesBackwardClockJumpWithoutWedging() {
        val pos1 = LatLng(48.5000, 9.0000)
        repository.onLocationChanged(pos1, currentTimeMs = 50_000L)
        assertNull(repository.forkDecisionState.value)

        // Simulated backward clock step (currentTimeMs < lastSearchTimeMs): must NOT wedge throttling
        val posApproach = LatLng(48.5072, 9.0000)
        repository.onLocationChanged(posApproach, currentTimeMs = 10_000L)
        assertNotNull("Backward clock step must not suppress subsequent fork detection", repository.forkDecisionState.value)
    }

    @Test
    @Tst("TST-MAP-086.3")
    fun getInstance_routesRepositoryOverload_doesNotPoisonSingletonCache() {
        ForkNavigationRepository.resetForTesting(null)
        val appContext = mockk<Context>(relaxed = true)
        every { appContext.applicationContext } returns appContext
        val mockBanal = mockk<BANALServiceRepository>(relaxed = true)
        every { mockBanal.currentLocation } returns MutableStateFlow(null)
        every { mockBanal.currentTrack } returns MutableStateFlow(emptyList())
        every { mockBanal.bSportType } returns MutableStateFlow(BSportType.BIKE)
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns MutableStateFlow(
            com.atrainingtracker.trainingtracker.settings.TuningConfig()
        )

        mockkObject(RoutesRepository.Companion)
        mockkObject(BANALServiceRepository.Companion)
        mockkObject(TuningPreferencesDataStore.Companion)
        try {
            every { RoutesRepository.getInstance(any()) } returns mockRoutesRepo
            every { BANALServiceRepository.getInstance(any()) } returns mockBanal
            every { TuningPreferencesDataStore.getInstance(any()) } returns mockTuning

            val unwired = ForkNavigationRepository.getInstance(mockRoutesRepo)
            val wired = ForkNavigationRepository.getInstance(appContext)
            assertTrue("getInstance(context) must return a distinct fully-wired singleton", wired !== unwired)
            assertTrue("Subsequent getInstance(context) must reuse the wired singleton", ForkNavigationRepository.getInstance(appContext) === wired)
            unwired.cancelScope()
        } finally {
            ForkNavigationRepository.resetForTesting(null)
            unmockkObject(RoutesRepository.Companion)
            unmockkObject(BANALServiceRepository.Companion)
            unmockkObject(TuningPreferencesDataStore.Companion)
        }
    }
}

