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

package com.atrainingtracker.trainingtracker.ui.theme

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose tests verifying [safePainterResource] defensive asset resolution
 * across valid resources, invalid/zero IDs, missing drawables, and vector fallbacks
 * (REQ-UI-312, TST-UI-272.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class SafePainterResourceContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-272.2")
    fun safePainterResource_resolvesValidDrawableWithoutCrashing() {
        var resolved: Painter? = null
        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    val painter = safePainterResource(id = R.drawable.ic_distance)
                    resolved = painter
                    Column {
                        Image(painter = painter, contentDescription = null)
                        Text("Valid Drawable")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        assertNotNull("Valid drawable must resolve to a non-null Painter", resolved)
        composeTestRule.onNodeWithText("Valid Drawable").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-272.2")
    fun safePainterResource_nonPositiveAndMissingIdsFallbackSafely() {
        var zeroNoFallback: Painter? = null
        var negativeWithFallback: Painter? = null
        var missingWithFallback: Painter? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    zeroNoFallback = safePainterResource(id = 0)
                    negativeWithFallback = safePainterResource(id = -1, fallback = Icons.Default.Info)
                    missingWithFallback = safePainterResource(id = 0x7f08ffff, fallback = Icons.Default.Info)
                    Text("Fallback Safe")
                }
            }
        }
        composeTestRule.waitForIdle()

        assertTrue(
            "id == 0 without fallback must return transparent ColorPainter",
            zeroNoFallback is ColorPainter
        )
        assertEquals(Color.Transparent, (zeroNoFallback as ColorPainter).color)
        assertTrue(
            "Negative id with fallback ImageVector must return VectorPainter",
            negativeWithFallback is VectorPainter
        )
        assertTrue(
            "Missing resource id with fallback ImageVector must return VectorPainter",
            missingWithFallback is VectorPainter
        )
        composeTestRule.onNodeWithText("Fallback Safe").assertIsDisplayed()
    }
}
