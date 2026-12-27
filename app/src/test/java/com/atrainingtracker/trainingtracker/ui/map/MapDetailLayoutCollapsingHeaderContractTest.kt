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

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.SplitPaneMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI & nested-scroll tests for [MapDetailLayout] verifying
 * the collapsible upper header/metadata architecture via [CollapsingAppBarNestedScrollConnection],
 * status-bar clearance for floating controls, and minimum map height guarantee
 * (REQ-UI-250 / ATT-2150; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutCollapsingHeaderContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePath(): List<PathPoint> = (0..12).map { i ->
        PathPoint(
            distance = i * 100.0,
            latLng = LatLng(48.13 + i * 0.001, 11.57 + i * 0.001),
            altitude = 520.0 + i * 2.0,
            timeSec = i * 20L,
            hr = 140 + i,
            speedMps = 7.2
        )
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testCollapsingAppBarNestedScrollConnection_supportsDynamicMaxHeight() {
        val connection = CollapsingAppBarNestedScrollConnection(initialAppBarMaxHeight = 120)
        assertEquals(120, connection.appBarMaxHeight)
        assertEquals(0, connection.appBarOffset)

        val consumedUp = connection.onPreScroll(Offset(0f, -90f), NestedScrollSource.UserInput)
        assertEquals(-90f, consumedUp.y, 0.5f)
        assertEquals(-90, connection.appBarOffset)

        // Dynamic max height shrink clamps offset cleanly
        connection.appBarMaxHeight = 60
        assertEquals(60, connection.appBarMaxHeight)
        assertEquals(-60, connection.appBarOffset)

        // Quick-return downward scroll expands back toward 0
        val consumedDown = connection.onPreScroll(Offset(0f, 40f), NestedScrollSource.UserInput)
        assertEquals(40f, consumedDown.y, 0.5f)
        assertEquals(-20, connection.appBarOffset)
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_collapsesHeaderAndMetadataAndMaintainsMinMapHeight() {
        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = samplePath(),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = true,
                        showMap = true,
                        showElevationProfile = true,
                        showTelemetryCharts = true
                    ),
                    header = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
                                .testTag("collapsing_header")
                        ) {
                            Text("Header")
                        }
                    },
                    metadataContent = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                                .testTag("collapsing_metadata")
                        ) {
                            Text("Metadata")
                        }
                    },
                    overlay = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("map_pane_bounds")
                        )
                    },
                    topEndActions = {
                        Box(modifier = Modifier.testTag("floating_action_marker")) {
                            Text("Action")
                        }
                    },
                    analyticsContent = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(700.dp)
                                .testTag("tall_analytics")
                        ) {
                            Text("Analytics Body")
                        }
                    }
                )
            }
        }
        composeRule.waitForIdle()

        val initialHeaderBounds = composeRule.onNodeWithTag("collapsing_header").getBoundsInRoot()
        val initialMetadataBounds = composeRule.onNodeWithTag("collapsing_metadata").getBoundsInRoot()
        val mapBounds = composeRule.onNodeWithTag("map_pane_bounds").getBoundsInRoot()
        composeRule.onNodeWithTag("floating_action_marker").assertIsDisplayed()

        assertTrue(
            "Metadata must appear directly beneath header",
            initialMetadataBounds.top >= initialHeaderBounds.bottom - 1.dp
        )
        assertTrue(
            "Map pane height (${mapBounds.height}) must honor MIN_MAP_HEIGHT (${SplitPaneMath.MIN_MAP_HEIGHT})",
            mapBounds.height >= SplitPaneMath.MIN_MAP_HEIGHT
        )

        // Swiping up inside the lower scrollable analytics pane collapses header + metadata upward
        composeRule.onRoot().performTouchInput {
            swipeUp(startY = height * 0.8f, endY = height * 0.25f)
        }
        composeRule.waitForIdle()

        val collapsedHeaderBounds = composeRule.onNodeWithTag("collapsing_header").getBoundsInRoot()
        assertTrue(
            "Header must translate upward on nested scroll (initial=${initialHeaderBounds.top}, collapsed=${collapsedHeaderBounds.top})",
            collapsedHeaderBounds.top < initialHeaderBounds.top
        )
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_guaranteesMinimumMapHeight() {
        assertEquals(120.dp, SplitPaneMath.MIN_MAP_HEIGHT)
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_floatingControlsOffsetCalculationLogic() {
        assertEquals(0, MapDetailViewportMath.calculateFloatingControlsTopOffsetPx(false, 80, 0))
        assertEquals(0, MapDetailViewportMath.calculateFloatingControlsTopOffsetPx(false, 80, 200))
        assertEquals(0, MapDetailViewportMath.calculateFloatingControlsTopOffsetPx(true, 80, 250))
        assertEquals(0, MapDetailViewportMath.calculateFloatingControlsTopOffsetPx(true, 80, 80))
        assertEquals(30, MapDetailViewportMath.calculateFloatingControlsTopOffsetPx(true, 80, 50))
        assertEquals(80, MapDetailViewportMath.calculateFloatingControlsTopOffsetPx(true, 80, 0))
    }
}
