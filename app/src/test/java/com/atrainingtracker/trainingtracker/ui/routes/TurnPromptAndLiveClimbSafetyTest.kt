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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.climbs.LiveClimbData
import com.atrainingtracker.trainingtracker.climbs.LiveClimbStatus
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.routes.ForkBranchOption
import com.atrainingtracker.trainingtracker.routes.ForkDecisionState
import com.atrainingtracker.trainingtracker.routes.ForkDirection
import com.atrainingtracker.trainingtracker.routes.MatchedRouteSegment
import com.atrainingtracker.trainingtracker.routes.SegmentMatchedRoute
import com.atrainingtracker.trainingtracker.routes.TurnCue
import com.atrainingtracker.trainingtracker.routes.TurnDirection
import com.atrainingtracker.trainingtracker.routes.TurnNavigationState
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.climbs.ClimbOnMapScreen
import com.atrainingtracker.trainingtracker.ui.climbs.LiveClimbSheet
import com.atrainingtracker.trainingtracker.ui.climbs.resolveLiveClimbCurrentDistance
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterTuningContent
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.segments.SegmentRoutesSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose tests verifying non-finite (`NaN` / `Infinity`) resilience across
 * [LiveClimbSheet], [ForkDecisionCard], [TurnPromptBanner], [RouteSegmentsBreakdownSection],
 * [SegmentRoutesSection], [ClimbOnMapScreen], and [ClusterTuningContent] (`REQ-STB-058.4`, `REQ-STB-058.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class TurnPromptAndLiveClimbSafetyTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-STB-058.4")
    @Test
    fun liveClimbSheet_andClusterTuningContent_handleNaNAndInfinityGracefully() {
        val climb = Climb(
            id = 1L, name = "Alpine Test Climb", startLat = 47.5, startLng = 11.5,
            endLat = 47.51, endLng = 11.51, distanceMeters = 1200.0, elevationGainMeters = 100.0,
            avgGradePercent = 8.0, maxGradePercent = 12.0, category = ClimbCategory.CAT_3,
            pathPoints = listOf(
                PathPoint(0.0, LatLng(47.5, 11.5), 500.0),
                PathPoint(1200.0, LatLng(47.51, 11.51), 600.0)
            )
        )
        val nanLiveClimb = LiveClimbData(
            climb = climb,
            status = LiveClimbStatus.ON_CLIMB,
            distanceToStart = Double.NaN,
            distanceToSummit = 600.0,
            remainingElevationGain = 50.0,
            currentGradePercent = Double.NaN,
            currentProgressFraction = Float.NaN
        )
        assertNull(resolveLiveClimbCurrentDistance(nanLiveClimb))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    LiveClimbSheet(liveClimb = nanLiveClimb)
                    ClusterTuningContent(
                        endpointTolerance = Float.NaN,
                        onEndpointToleranceChange = {},
                        apexTolerance = Float.POSITIVE_INFINITY,
                        onApexToleranceChange = {},
                        distanceTolerance = Float.NEGATIVE_INFINITY,
                        onDistanceToleranceChange = {},
                        altitudePositionTolerance = 9999f,
                        onAltitudePositionToleranceChange = {},
                        clusterScoreThreshold = Float.NaN,
                        onClusterScoreThresholdChange = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Alpine Test Climb").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cluster_tuning_show_details_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("NaN", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Infinity", substring = true).assertDoesNotExist()
    }

    @Tst("TST-STB-058.5")
    @Test
    fun navigationCardsSectionBreakdownsAndClimbScreen_surviveNaNAndInfinityWithoutCrashing() {
        val forkState = ForkDecisionState(
            divergenceCoordinate = LatLng(48.51, 9.0),
            distanceToForkMeters = Double.NaN,
            branches = listOf(
                ForkBranchOption(1L, "Safe Fork Route", 20000.0, 200.0, ForkDirection.LEFT, -30.0)
            ),
            isApproaching = true
        )
        val turnCue = TurnCue(
            id = 1L,
            latLng = LatLng(48.51, 9.0),
            distanceFromStart = 100.0,
            direction = TurnDirection.RIGHT,
            wayName = "Hauptstraße"
        )
        val turnState = TurnNavigationState(
            upcomingCue = turnCue,
            distanceToNextCueMeters = Double.NaN,
            isApproaching = true,
            isTurnNow = false,
            isOffRoute = false
        )
        val offRouteState = TurnNavigationState(
            crossTrackDistanceMeters = Double.POSITIVE_INFINITY,
            isOffRoute = true
        )
        val segSummary = SegmentSummary(
            stravaId = 10L, name = "Alpine Segment", bSportType = BSportType.BIKE,
            climbCategory_raw = 0, climbCategory = "", prTime_raw = 0, prTime = "--:--",
            city = "", distance = "", distance_raw = 500.0,
            averageGrade_raw = Double.NaN, averageGrade = "", maxGrade = "8%",
            elevationGain_raw = 40.0, elevationGain = "40 m",
            elevationMin = "500 m", elevationMax = "540 m", map_polyline = ""
        )
        val matchedSegment = MatchedRouteSegment(
            segment = SegmentWithPath(segSummary, emptyList()),
            startDistanceMeters = Double.NaN,
            endDistanceMeters = 500.0,
            startPathIndex = 0,
            endPathIndex = 1
        )
        val routeSummary = RouteSummary(
            id = 20L, externalId = "ext20", name = "Valley Route", description = "", isSelected = false,
            distance = 15000.0, elevationGain = 200.0, bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX, syncedAt = 0L
        )
        val matchedRoute = SegmentMatchedRoute(
            route = RouteWithPath(routeSummary, emptyList()),
            startDistanceMeters = Double.POSITIVE_INFINITY,
            endDistanceMeters = 1000.0
        )
        val nanClimb = Climb(
            id = 30L, name = "Corrupt Climb", startLat = 48.13, startLng = 11.57,
            endLat = 48.14, endLng = 11.58, distanceMeters = 800.0, elevationGainMeters = 60.0,
            avgGradePercent = Double.NaN, maxGradePercent = Double.POSITIVE_INFINITY,
            category = ClimbCategory.CAT_4,
            pathPoints = listOf(
                PathPoint(0.0, LatLng(48.13, 11.57), Double.NaN),
                PathPoint(800.0, LatLng(48.14, 11.58), 560.0)
            )
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        ForkDecisionCard(decisionState = forkState)
                        TurnPromptBanner(navigationState = turnState, overlayAlpha = Float.NaN, dismissDurationSec = 0)
                        TurnPromptBanner(navigationState = offRouteState, overlayAlpha = Float.POSITIVE_INFINITY, dismissDurationSec = 0)
                        RouteSegmentsBreakdownSection(segments = listOf(matchedSegment))
                        SegmentRoutesSection(matchingRoutes = listOf(matchedRoute))
                        ClimbOnMapScreen(climb = nanClimb, showMap = false)
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Safe Fork Route").assertIsDisplayed()
        composeTestRule.onNodeWithText("Hauptstraße").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpine Segment").assertIsDisplayed()
        composeTestRule.onNodeWithText("Valley Route").assertIsDisplayed()
        composeTestRule.onNodeWithText("Corrupt Climb").assertIsDisplayed()
        composeTestRule.onNodeWithText("NaN", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Infinity", substring = true).assertDoesNotExist()
    }
}
