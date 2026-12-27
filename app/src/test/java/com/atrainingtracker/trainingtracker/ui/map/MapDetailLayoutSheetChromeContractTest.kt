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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI contract tests for [MapDetailLayout] verifying that
 * bottom-sheet chrome (`MinimumDragHandle` + `SheetShape`) is controlled by
 * `MapDetailDisplayOptions.isBottomSheet` independently of `useStatusBarsPadding`
 * (REQ-UI-498.2, REQ-UI-498.3 / TST-UI-498.2, TST-UI-498.3; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutSheetChromeContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_isBottomSheetControlsDragHandleIndependentlyOfStatusBarsPadding() {
        val defaultOptions = MapDetailDisplayOptions()
        assertFalse("useStatusBarsPadding=true must default isBottomSheet=false", defaultOptions.isBottomSheet)
        assertTrue(
            "useStatusBarsPadding=false must default isBottomSheet=true",
            MapDetailDisplayOptions(useStatusBarsPadding = false).isBottomSheet
        )

        var isBottomSheet by mutableStateOf(false)

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = null,
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        isBottomSheet = isBottomSheet,
                        showHeader = true,
                        showMap = false,
                        showElevationProfile = false,
                        showTelemetryCharts = false
                    ),
                    header = {
                        Box(modifier = Modifier.fillMaxWidth().height(56.dp).testTag("chrome_header")) {
                            Text("Tab Embedded Header")
                        }
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chrome_header").assertIsDisplayed()
        val nonSheetTop = composeRule.onNodeWithTag("chrome_header").getBoundsInRoot().top
        assertEquals(
            "With isBottomSheet=false, MinimumDragHandle must be omitted so header starts at 0.dp",
            0f,
            nonSheetTop.value,
            0.5f
        )

        // Enabling isBottomSheet=true inserts MinimumDragHandle (8.dp + 3.dp + 4.dp = 15.dp) above header
        composeRule.runOnUiThread { isBottomSheet = true }
        composeRule.waitForIdle()
        val sheetTop = composeRule.onNodeWithTag("chrome_header").getBoundsInRoot().top
        assertTrue(
            "With isBottomSheet=true, MinimumDragHandle must offset header downward by ~15.dp (got $sheetTop)",
            sheetTop >= 14.dp
        )
    }
}
