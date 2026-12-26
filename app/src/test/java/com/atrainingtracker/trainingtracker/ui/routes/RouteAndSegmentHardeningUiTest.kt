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

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.routes.MatchedRouteSegment
import com.atrainingtracker.trainingtracker.routes.RouteSegmentMatcher
import com.atrainingtracker.trainingtracker.routes.SegmentMatchedRoute
import com.atrainingtracker.trainingtracker.routes.TurnCue
import com.atrainingtracker.trainingtracker.routes.TurnDirection
import com.atrainingtracker.trainingtracker.routes.TurnNavigationState
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.segments.rememberMatchingRoutesForSegment
import com.atrainingtracker.trainingtracker.ui.segments.segmentlist.SegmentFilterCriteria
import com.atrainingtracker.trainingtracker.ui.segments.segmentlist.SegmentListViewModel
import com.atrainingtracker.trainingtracker.ui.segments.segmentlist.StarredSegmentsScreen
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Behavioral Robolectric Compose UI verification suite for `REQ-MAP-088` / `TST-MAP-088` (`ATT-10273`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class RouteAndSegmentHardeningUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun samplePath(): List<PathPoint> = listOf(
        PathPoint(0.0, LatLng(48.100, 11.500), 500.0),
        PathPoint(500.0, LatLng(48.104, 11.500), 520.0),
        PathPoint(1000.0, LatLng(48.108, 11.500), 540.0)
    )

    private fun sampleRoute(id: Long, name: String, isSelected: Boolean = false): RouteWithPath =
        RouteWithPath(
            summary = RouteSummary(
                id = id,
                externalId = "ext_$id",
                name = name,
                description = "Desc $id",
                isSelected = isSelected,
                distance = 1000.0,
                elevationGain = 40.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = samplePath()
        )

    private fun sampleSegment(stravaId: Long, name: String): SegmentWithPath =
        SegmentWithPath(
            summary = SegmentSummary(
                stravaId = stravaId,
                name = name,
                bSportType = BSportType.BIKE,
                climbCategory_raw = 3,
                climbCategory = "Cat 3",
                prTime_raw = 0,
                prTime = "",
                city = "",
                distance = "1.0 km",
                distance_raw = 1000.0,
                averageGrade_raw = 4.0,
                averageGrade = "4.0%",
                maxGrade = "7.0%",
                elevationGain_raw = 40.0,
                elevationGain = "40 m",
                elevationMin = "500 m",
                elevationMax = "540 m",
                map_polyline = ""
            ),
            path = samplePath()
        )

    @Tst("TST-MAP-088.1")
    @Test
    fun testRouteAndSegmentMatchers_forwardDispatcherOffMainWithoutDoubleDispatch_tstMap088_1() {
        val routeMatchThread = AtomicReference<String?>()
        val segmentMatchThread = AtomicReference<String?>()
        val bgExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "att-matcher-bg-worker")
        }
        val bgDispatcher = bgExecutor.asCoroutineDispatcher()
        val route = sampleRoute(1L, "Test Loop")
        val segment = sampleSegment(42L, "Test Climb")

        mockkObject(RouteSegmentMatcher)
        try {
            every { RouteSegmentMatcher.matchSegmentsPure(any(), any(), any()) } answers {
                routeMatchThread.set(Thread.currentThread().name)
                listOf(
                    MatchedRouteSegment(
                        segment = segment,
                        startDistanceMeters = 0.0,
                        endDistanceMeters = 1000.0,
                        startPathIndex = 0,
                        endPathIndex = 2
                    )
                )
            }
            every { RouteSegmentMatcher.findRoutesContainingSegmentPure(any(), any()) } answers {
                segmentMatchThread.set(Thread.currentThread().name)
                listOf(
                    SegmentMatchedRoute(
                        route = route,
                        startDistanceMeters = 0.0,
                        endDistanceMeters = 1000.0
                    )
                )
            }

            var matchedSegmentsResult: List<MatchedRouteSegment> = emptyList()
            var matchedRoutesResult: List<SegmentMatchedRoute> = emptyList()

            composeTestRule.setContent {
                val matchedSegs by rememberMatchedRouteSegments(
                    path = route.path,
                    allSegments = listOf(segment),
                    bSportType = BSportType.BIKE,
                    matcherDispatcher = bgDispatcher
                )
                val matchedRoutes by rememberMatchingRoutesForSegment(
                    segmentPath = segment.path,
                    segmentSummary = segment.summary,
                    candidateRoutes = listOf(route),
                    matcherDispatcher = bgDispatcher
                )
                matchedSegmentsResult = matchedSegs
                matchedRoutesResult = matchedRoutes
            }

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                matchedSegmentsResult.isNotEmpty() && matchedRoutesResult.isNotEmpty()
            }

            val mainThreadName = Looper.getMainLooper().thread.name
            assertTrue(
                "Expected att-matcher-bg-worker thread, was ${routeMatchThread.get()}",
                routeMatchThread.get()?.startsWith("att-matcher-bg-worker") == true
            )
            assertTrue(
                "Expected att-matcher-bg-worker thread, was ${segmentMatchThread.get()}",
                segmentMatchThread.get()?.startsWith("att-matcher-bg-worker") == true
            )
            assertNotEquals(mainThreadName, routeMatchThread.get())
            assertNotEquals(mainThreadName, segmentMatchThread.get())
        } finally {
            unmockkObject(RouteSegmentMatcher)
            bgDispatcher.close()
            bgExecutor.shutdownNow()
        }
    }

    @Tst("TST-MAP-088.1")
    @Test
    fun testStarredSegmentsScreen_collectsViewModelRoutesReactively_tstMap088_1() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val segmentsFlow = MutableStateFlow(listOf(sampleSegment(10L, "Bergpass")))
        val routesFlow = MutableStateFlow(listOf(sampleRoute(7L, "Background Route")))

        val mockSegmentsRepo = mockk<SegmentsRepository>(relaxed = true)
        val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        every { mockSegmentsRepo.connectedToStrava } returns true
        every { mockSegmentsRepo.allSegmentsWithPath } returns segmentsFlow
        every { mockSegmentsRepo.refreshingSports } returns MutableStateFlow(emptySet())
        every { mockRoutesRepo.allRoutes } returns routesFlow
        every { mockBanalRepo.currentLocation } returns MutableStateFlow(null)

        val viewModel = SegmentListViewModel(
            application = app,
            segmentsRepository = mockSegmentsRepo,
            routesRepository = mockRoutesRepo,
            banalServiceRepository = mockBanalRepo
        )
        // Before StarredSegmentsScreen composes, SharingStarted.WhileSubscribed(5000) StateFlow has no collector
        assertTrue(viewModel.routes.value.isEmpty())

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                StarredSegmentsScreen(
                    viewModel = viewModel,
                    onConnectToStrava = {}
                )
            }
        }

        // StarredSegmentsScreen MUST collect viewModel.routes via collectAsStateWithLifecycle()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            viewModel.routes.value.size == 1
        }
        assertEquals(7L, viewModel.routes.value.first().id)
    }

    @Tst("TST-MAP-088.2")
    @Test
    fun testTurnPromptBanner_consecutiveUnnamedSameDirectionCuesRearmAndRespectTimer_tstMap088_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val leftLabel = context.getString(TurnDirection.LEFT.displayNameResId)

        val cue1 = TurnCue(
            id = 0L,
            latLng = LatLng(48.100, 11.500),
            distanceFromStart = 300.0,
            direction = TurnDirection.LEFT,
            wayName = ""
        )
        val cue2 = TurnCue(
            id = 0L,
            latLng = LatLng(48.105, 11.505),
            distanceFromStart = 650.0,
            direction = TurnDirection.LEFT,
            wayName = ""
        )

        var navState by mutableStateOf(
            TurnNavigationState(
                activeRouteId = 1L,
                upcomingCue = cue1,
                distanceToNextCueMeters = 90.0,
                isApproaching = true,
                isTurnNow = false,
                isOffRoute = false,
                passedCuesCount = 0,
                totalCuesCount = 2
            )
        )
        var dismissCount = 0

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                TurnPromptBanner(
                    navigationState = navState,
                    promptsEnabled = true,
                    dismissDurationSec = 2,
                    onDismiss = { dismissCount++ }
                )
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithText(leftLabel).assertIsDisplayed()

        // 1-Hz countdown distance tick on SAME cue must NOT reset timer
        composeTestRule.mainClock.advanceTimeBy(1200L)
        navState = navState.copy(distanceToNextCueMeters = 75.0)
        composeTestRule.mainClock.advanceTimeBy(1000L)
        composeTestRule.mainClock.advanceTimeBy(500L) // allow AnimatedVisibility exit animation to complete
        composeTestRule.waitForIdle()
        assertEquals("Cue 1 should auto-dismiss after 2s even with 1-Hz distance ticks", 1, dismissCount)
        assertTrue(composeTestRule.onAllNodesWithText(leftLabel).fetchSemanticsNodes().isEmpty())

        // Second consecutive unnamed LEFT cue approaches -> MUST re-arm (isDismissed = false) and display!
        navState = TurnNavigationState(
            activeRouteId = 1L,
            upcomingCue = cue2,
            distanceToNextCueMeters = 95.0,
            isApproaching = true,
            isTurnNow = false,
            isOffRoute = false,
            passedCuesCount = 1,
            totalCuesCount = 2
        )
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(leftLabel).assertIsDisplayed()

        // Cue 2 also auto-dismisses cleanly after 2s
        composeTestRule.mainClock.advanceTimeBy(2100L)
        composeTestRule.waitForIdle()
        assertEquals(2, dismissCount)

        // Far-to-approaching transition on Cue 3 must start timer once isApproaching flips false -> true
        val cue3 = TurnCue(
            id = 0L,
            latLng = LatLng(48.110, 11.510),
            distanceFromStart = 1200.0,
            direction = TurnDirection.LEFT,
            wayName = ""
        )
        navState = TurnNavigationState(
            activeRouteId = 1L,
            upcomingCue = cue3,
            distanceToNextCueMeters = 400.0,
            isApproaching = false,
            isTurnNow = false,
            isOffRoute = false,
            passedCuesCount = 2,
            totalCuesCount = 3
        )
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(2500L)
        assertEquals(2, dismissCount)

        navState = navState.copy(distanceToNextCueMeters = 90.0, isApproaching = true)
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(leftLabel).assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(2100L)
        composeTestRule.waitForIdle()
        assertEquals("Far-to-approaching transition must arm and complete auto-dismiss timer", 3, dismissCount)
    }

    @Tst("TST-MAP-088.2")
    @Test
    fun testRoutesScreenAndStarredSegmentsScreen_disappearedSelectionAutoClearsWithoutBlankScreen_tstMap088_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val routesTitle = context.getString(R.string.routes)
        val editRouteTitle = context.getString(R.string.route_edit)
        val routesFlow = MutableStateFlow(listOf(sampleRoute(101L, "Disappearing Route")))

        val mockRoutesVm = mockk<RoutesViewModel>(relaxed = true)
        every { mockRoutesVm.routes } returns routesFlow
        every { mockRoutesVm.segments } returns MutableStateFlow(emptyList())
        every { mockRoutesVm.sortOrder } returns MutableStateFlow(RouteSortOrder.NAME)
        every { mockRoutesVm.filterCriteria } returns MutableStateFlow(RouteFilterCriteria())
        every { mockRoutesVm.isLocationAvailable } returns MutableStateFlow(false)
        every { mockRoutesVm.isSyncingStrava } returns MutableStateFlow(false)
        every { mockRoutesVm.syncStravaStatus } returns MutableStateFlow(null)
        every { mockRoutesVm.activeNavigatedRouteId } returns MutableStateFlow(null)
        every { mockRoutesVm.batchImportProgress } returns MutableStateFlow(null)
        every { mockRoutesVm.batchImportResult } returns MutableStateFlow(null)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RoutesScreen(viewModel = mockRoutesVm)
            }
        }
        composeTestRule.onNodeWithText(routesTitle).assertIsDisplayed()
        // Tap route card to open RouteOnMapScreen detail view (list header disappears)
        composeTestRule.onNodeWithText("Disappearing Route").performClick()
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithText(routesTitle).fetchSemanticsNodes().isEmpty())

        // Remove the route while viewing detail map -> stale selectedRouteIdForDetails auto-clears back to list (ZERO blank screen!)
        routesFlow.value = emptyList()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText(routesTitle).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(routesTitle).assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText(editRouteTitle).fetchSemanticsNodes().isEmpty())
    }

    @Tst("TST-MAP-088.2")
    @Test
    fun testStarredSegmentsScreen_disappearedSelectedSegmentAutoClearsWithoutBlankScreen_tstMap088_2() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val bikeTabLabel = app.getString(R.string.workout_summaries_tab_bike)
        val segmentsFlow = MutableStateFlow(listOf(sampleSegment(202L, "Vanishing Climb")))
        val routesFlow = MutableStateFlow(listOf(sampleRoute(10L, "Context Route")))

        val mockSegmentsRepo = mockk<SegmentsRepository>(relaxed = true)
        val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        every { mockSegmentsRepo.connectedToStrava } returns true
        every { mockSegmentsRepo.allSegmentsWithPath } returns segmentsFlow
        every { mockSegmentsRepo.refreshingSports } returns MutableStateFlow(emptySet())
        every { mockRoutesRepo.allRoutes } returns routesFlow
        every { mockBanalRepo.currentLocation } returns MutableStateFlow(null)

        val viewModel = SegmentListViewModel(
            application = app,
            segmentsRepository = mockSegmentsRepo,
            routesRepository = mockRoutesRepo,
            banalServiceRepository = mockBanalRepo
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                StarredSegmentsScreen(
                    viewModel = viewModel,
                    onConnectToStrava = {}
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("Vanishing Climb").fetchSemanticsNodes().isNotEmpty()
        }

        // Tap segment to open SegmentOnMapScreen detail view (list tabs disappear)
        composeTestRule.onNodeWithText("Vanishing Climb").performClick()
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithText(bikeTabLabel).fetchSemanticsNodes().isEmpty())

        // Segment disappears on refresh/filter -> stale selectedSegmentId auto-clears back to list (ZERO blank screen!)
        segmentsFlow.value = emptyList()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText(bikeTabLabel).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(bikeTabLabel).assertIsDisplayed()
    }

    @Tst("TST-MAP-088.4")
    @Test
    fun testEditRouteScreen_keysRememberStateOnRouteIdentityAndTitle_tstMap088_4() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val saveLabel = context.getString(R.string.save)

        // Two sequential unsaved GPX routes both have id == 0L!
        val firstRoute = RouteSummary(
            id = 0L, externalId = "file1.gpx", name = "First GPX",
            description = "First Desc", isSelected = false,
            distance = 5000.0, elevationGain = 100.0,
            bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX
        )
        val secondRoute = RouteSummary(
            id = 0L, externalId = "file2.gpx", name = "Second GPX",
            description = "Second Desc", isSelected = false,
            distance = 8000.0, elevationGain = 200.0,
            bSportType = BSportType.RUN, source = RouteSource.LOCAL_GPX
        )

        var currentSummary by mutableStateOf(firstRoute)
        var currentTitle by mutableStateOf("Route 1 of 2")
        var lastSaved: RouteSummary? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditRouteScreen(
                    routeSummary = currentSummary,
                    title = currentTitle,
                    onSave = { lastSaved = it },
                    onCancel = {}
                )
            }
        }

        // User edits Route 1 name
        composeTestRule.onNodeWithText("First GPX").performTextReplacement("Edited First")
        composeTestRule.onNodeWithText("Edited First").assertIsDisplayed()

        // Advance to Route 2 (also id == 0L, different externalId & title)
        currentSummary = secondRoute
        currentTitle = "Route 2 of 2"
        composeTestRule.waitForIdle()

        // Fields MUST reset to Route 2's values, NOT retain "Edited First"
        composeTestRule.onNodeWithText("Second GPX").assertIsDisplayed()
        composeTestRule.onNodeWithText("Second Desc").assertIsDisplayed()

        composeTestRule.onNodeWithText(saveLabel).performClick()
        assertEquals("Second GPX", lastSaved?.name)
        assertEquals(BSportType.RUN, lastSaved?.bSportType)
    }

    @Tst("TST-MAP-088.4")
    @Test
    fun testRouteTabbedScreen_selectAllUsesSingleBatchCallback_tstMap088_4() {
        val routes = listOf(
            sampleRoute(1L, "Route A", isSelected = false),
            sampleRoute(2L, "Route B", isSelected = false),
            sampleRoute(3L, "Route C", isSelected = false)
        )
        val batchCalls = mutableListOf<Pair<List<Long>, Boolean>>()
        val singleCalls = mutableListOf<Pair<Long, Boolean>>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                val pagerState = rememberPagerState(pageCount = { 4 })
                RouteTabbedScreen(
                    routesWithPath = routes,
                    pagerState = pagerState,
                    allSportsListState = rememberLazyListState(),
                    bikeListState = rememberLazyListState(),
                    runListState = rememberLazyListState(),
                    otherListState = rememberLazyListState(),
                    onMapClick = {},
                    onHeaderClick = {},
                    onToggleSelection = { id, sel -> singleCalls += (id to sel) },
                    onToggleBatchSelection = { ids, sel -> batchCalls += (ids to sel) },
                    onDeleteConfirmed = {},
                    onImportClick = {},
                    onSyncStravaClick = {},
                    isSyncing = false,
                    sortOrder = RouteSortOrder.NAME,
                    onSortOrderChange = {},
                    scrollToTop = false,
                    isLocationAvailable = false
                )
            }
        }

        // Click the Select-All Switch in the collapsing header (composed after RouteTabsPager's 3 route switches)
        val switchMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        composeTestRule.onAllNodes(switchMatcher).onLast().performClick()
        composeTestRule.waitForIdle()

        assertEquals("Select-All must dispatch one batch callback", 1, batchCalls.size)
        assertEquals(listOf(1L, 2L, 3L), batchCalls.first().first)
        assertTrue(batchCalls.first().second)
        assertFalse("Select-All must not fall back to N individual calls", singleCalls.isNotEmpty())
    }
}
