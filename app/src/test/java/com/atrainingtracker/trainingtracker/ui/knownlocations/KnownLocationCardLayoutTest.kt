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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Behavioral Compose UI layout tests for [KnownLocationCard] verifying altitude separation,
 * canonical [Bike, Run, Other] starts ordering, routes cross-link, and 175x120dp map thumbnail
 * (REQ-UI-195, REQ-UI-217, REQ-UI-469, REQ-UI-470.6, REQ-UI-2785.1, TST-UI-149.1, TST-UI-465).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class KnownLocationCardLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun sampleLocation(): KnownLocationItem = KnownLocationItem(
        id = 7L,
        name = "Marienplatz",
        altitude = 520.0,
        radius = 200,
        latLng = LatLng(48.137, 11.576),
        hitCount = 10,
        isLocked = true,
        source = ElevationSource.MANUAL_USER
    )

    @Tst("TST-UI-149.1", "TST-UI-161", "TST-UI-171", "TST-UI-203", "TST-UI-465", "TST-UI-2815")
    @Test
    fun testKnownLocationCard_rendersAltitudeAboveSportBreakdownAndRoutesCrossLinkWith175x120Thumbnail() {
        var mapClicked = false
        var routesClicked = false
        val clickedSports = mutableListOf<BSportType>()
        val linkedCluster = WorkoutCluster(
            id = 1L,
            name = "Isar Loop",
            probableSportId = 1L,
            startLat = 48.137,
            startLng = 11.576,
            endLat = 48.137,
            endLng = 11.576,
            maxDispLat = 48.20,
            maxDispLng = 11.60,
            refDistance = 20000.0,
            hitCount = 5
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    KnownLocationCard(
                        item = sampleLocation(),
                        isMetric = true,
                        linkedClusters = listOf(linkedCluster),
                        startsCount = 10,
                        sportStarts = SportStartsCount(bike = 5, run = 3, other = 2),
                        onEdit = {},
                        onShowOnMap = { mapClicked = true },
                        onShowWorkoutsForSport = { _, sport -> clickedSports.add(sport) },
                        onShowRoutes = { routesClicked = true },
                        onDelete = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Marienplatz").assertIsDisplayed()
        composeTestRule.onNodeWithText("520 m").assertIsDisplayed()

        // Verify altitude is positioned vertically above routes cross-link and starts row
        val altBounds = composeTestRule.onNodeWithText("520 m", useUnmergedTree = true).getBoundsInRoot()
        val routesBounds = composeTestRule.onNodeWithTag("location_routes_badge_7", useUnmergedTree = true).getBoundsInRoot()
        val startsBounds = composeTestRule.onNodeWithTag("location_starts_badge_7", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(
            "Altitude metric must appear above routes cross-link (alt=${altBounds.bottom}, routes=${routesBounds.top})",
            altBounds.bottom <= routesBounds.top + 4.dp
        )
        assertTrue(
            "Routes cross-link must appear above starts row (routes=${routesBounds.bottom}, starts=${startsBounds.top})",
            routesBounds.bottom <= startsBounds.top + 4.dp
        )

        // Verify canonical sport order [Bike -> Run -> Other] horizontally
        val bikeBounds = composeTestRule.onNodeWithTag("location_starts_badge_7_bike").getBoundsInRoot()
        val runBounds = composeTestRule.onNodeWithTag("location_starts_badge_7_run").getBoundsInRoot()
        val otherBounds = composeTestRule.onNodeWithTag("location_starts_badge_7_other").getBoundsInRoot()
        assertTrue("Bike must precede Run", bikeBounds.left < runBounds.left)
        assertTrue("Run must precede Other", runBounds.left < otherBounds.left)

        // Verify 175x120dp map thumbnail dimensions (REQ-UI-2785.1)
        val mapNode = composeTestRule.onNodeWithTag("location_map_preview_7", useUnmergedTree = true)
        val mapBounds = mapNode.assertIsDisplayed().getBoundsInRoot()
        assertTrue("Thumbnail width must be ~175dp, got ${mapBounds.width}", abs(mapBounds.width.value - 175f) <= 2f)
        assertTrue("Thumbnail height must be ~120dp, got ${mapBounds.height}", abs(mapBounds.height.value - 120f) <= 2f)

        // Verify callbacks
        composeTestRule.onNodeWithTag("location_starts_badge_7_bike").performClick()
        composeTestRule.onNodeWithTag("location_routes_badge_7").performClick()
        mapNode.performClick()

        assertEquals(listOf(BSportType.BIKE), clickedSports)
        assertTrue("Routes badge click must invoke onShowRoutes", routesClicked)
        assertTrue("Map preview click must invoke onShowOnMap", mapClicked)
    }

    @Test
    fun testKnownLocationZoomMath_producesValidCalibratedZoom() {
        val zoom = KnownLocationZoomMath.calculateThumbnailZoom(200, 48.137)
        assertTrue("Calibrated zoom must be finite and within map bounds, got $zoom", zoom in 8f..20f)
    }
}
