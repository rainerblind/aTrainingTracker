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

package com.atrainingtracker.trainingtracker.ui.common.filters

import android.app.Application
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI test suite for [NumericIntervalFilterSection] verifying preset chip
 * selection/toggle and decimal text input retention (REQ-UI-509.2, TST-UI-509.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class NumericIntervalFilterSectionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-509.1")
    fun numericIntervalFilterSection_presetToggleAndDecimalInputRetainBuffers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val minLabel = "${context.getString(R.string.filter_min_label)} (km)"
        val presets = FilterFormattingUtils.getDistancePresets(isImperial = false)
        var capturedMin: Double? = null
        var capturedMax: Double? = null
        var capturedMinText = ""
        var capturedMaxText = ""

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    var minM by remember { mutableStateOf<Double?>(null) }
                    var maxM by remember { mutableStateOf<Double?>(null) }
                    var minT by remember { mutableStateOf("") }
                    var maxT by remember { mutableStateOf("") }
                    NumericIntervalFilterSection(
                        title = "Distance",
                        unit = "km",
                        presets = presets,
                        minMeters = minM,
                        maxMeters = maxM,
                        minText = minT,
                        maxText = maxT,
                        multiplier = 1000.0,
                        onBoundsChange = { newMin, newMax, newMinT, newMaxT ->
                            minM = newMin
                            maxM = newMax
                            minT = newMinT
                            maxT = newMaxT
                            capturedMin = newMin
                            capturedMax = newMax
                            capturedMinText = newMinT
                            capturedMaxText = newMaxT
                        },
                        formatInputValue = { m, mult -> FilterFormattingUtils.formatDistanceInputValue(m, mult) }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Tap preset "10 - 25 km" -> sets bounds to 10_000m..25_000m
        composeTestRule.onNodeWithText("10 - 25 km").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(10_000.0, capturedMin!!, 0.001)
        assertEquals(25_000.0, capturedMax!!, 0.001)
        assertEquals("10", capturedMinText)
        assertEquals("25", capturedMaxText)

        // Tap active preset again -> toggles off
        composeTestRule.onNodeWithText("10 - 25 km").performClick()
        composeTestRule.waitForIdle()
        assertNull(capturedMin)
        assertNull(capturedMax)
        assertEquals("", capturedMinText)

        // Typing intermediate decimal "1." retains trailing decimal point in buffer
        composeTestRule.onNodeWithText(minLabel).performTextInput("1.")
        composeTestRule.waitForIdle()
        assertEquals("1.", capturedMinText)
        assertEquals(1000.0, capturedMin!!, 0.001)
    }
}
