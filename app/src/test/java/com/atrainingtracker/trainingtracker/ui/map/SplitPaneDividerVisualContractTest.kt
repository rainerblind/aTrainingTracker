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
import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.down
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.SplitPaneDivider
import com.atrainingtracker.trainingtracker.ui.components.core.SplitPaneMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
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
 * Behavioral Robolectric Compose UI & unit tests for [SplitPaneDivider], [SplitPaneMath],
 * and [MapDetailLayout] splitter gating (REQ-UI-223, TST-UI-177.2; REQ-UI-2824.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class SplitPaneDividerVisualContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-UI-2824.2")
    fun testSplitPaneDivider_renders48DpTouchTargetAndDispatchesDragAndDoubleTapReset() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val splitterCd = context.getString(R.string.map_splitter_content_description)
        assertEquals(48.dp, SplitPaneMath.DIVIDER_TOUCH_HEIGHT)
        assertEquals(32.dp, SplitPaneMath.GRIP_WIDTH)
        assertEquals(4.dp, SplitPaneMath.GRIP_HEIGHT)

        val deltas = mutableListOf<Float>()
        var resetCount = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                SplitPaneDivider(
                    onDelta = { deltas.add(it) },
                    onReset = { resetCount++ }
                )
            }
        }
        composeRule.waitForIdle()

        val node = composeRule.onNodeWithContentDescription(splitterCd).assertIsDisplayed()
        assertEquals(48f, node.getBoundsInRoot().height.value, 0.5f)

        node.performTouchInput {
            down(center)
            moveBy(Offset(0f, 150f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue("Vertical drag must emit positive delta values", deltas.any { it > 0f })

        node.performTouchInput {
            doubleClick(Offset(centerX, centerY))
        }
        composeRule.waitForIdle()
        assertEquals("Double-tap must invoke onReset", 1, resetCount)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapDetailLayout_gatesSplitterOnLowerSectionAndClampsSplitMath() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val splitterCd = context.getString(R.string.map_splitter_content_description)
        var hasLowerAnalytics by mutableStateOf(false)

        val available = SplitPaneMath.calculateAvailableHeight(totalHeightPx = 1000f, dividerHeightPx = 100f)
        assertEquals(900f, available, 1e-4f)
        val minFrac = SplitPaneMath.calculateMinFraction(180f, available)
        val maxFrac = SplitPaneMath.calculateMaxFraction(270f, available, minFrac)
        assertEquals(0.2f, minFrac, 1e-4f)
        assertEquals(0.7f, maxFrac, 1e-4f)
        assertEquals(maxFrac, SplitPaneMath.updateFraction(0.5f, 900f, available, minFrac, maxFrac), 1e-4f)
        assertEquals(minFrac, SplitPaneMath.updateFraction(0.5f, -900f, available, minFrac, maxFrac), 1e-4f)

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = listOf(
                        PathPoint(0.0, LatLng(48.13, 11.57), 500.0),
                        PathPoint(200.0, LatLng(48.14, 11.58), 520.0)
                    ),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = false,
                        showMap = true,
                        showElevationProfile = false,
                        showTelemetryCharts = false
                    ),
                    header = { Text("Header") },
                    analyticsContent = if (hasLowerAnalytics) {
                        { Text("Lower Analytics") }
                    } else {
                        null
                    }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(splitterCd).assertDoesNotExist()

        composeRule.runOnUiThread { hasLowerAnalytics = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(splitterCd).assertIsDisplayed()
    }
}
