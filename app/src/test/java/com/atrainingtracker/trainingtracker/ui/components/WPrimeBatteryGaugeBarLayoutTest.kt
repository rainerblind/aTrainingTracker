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

package com.atrainingtracker.trainingtracker.ui.components

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryState
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeWarningLevel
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

/**
 * Behavioral Compose UI & layout stability tests for [WPrimeBatteryGaugeBar]
 * (REQ-UI-416, TST-UI-379.3, TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WPrimeBatteryGaugeBarLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-379.3")
    fun fixedHeightSlotAndActiveBadgeRenderAt14Dp() {
        assertEquals(14.dp, W_PRIME_BATTERY_GAUGE_HEIGHT)
        assertEquals(3.dp, W_PRIME_BATTERY_END_PADDING)
        assertEquals(2.dp, W_PRIME_BATTERY_TERMINAL_WIDTH)
        assertEquals(6.dp, W_PRIME_BATTERY_TERMINAL_HEIGHT)
        assertEquals(3.dp, W_PRIME_BATTERY_CORNER_RADIUS)
        assertEquals(28.dp, W_PRIME_BATTERY_BADGE_MIN_WIDTH)

        val activeState = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 15.0,
            totalKj = 20.0,
            timestampMs = 10_000L,
            nowMs = 10_500L
        )
        assertFalse(activeState.isStale)
        assertEquals(75, activeState.percentage)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WPrimeBatteryGaugeBar(state = activeState, showBadge = true)
                }
            }
        }
        composeTestRule.waitForIdle()

        val containerBounds = composeTestRule.onNodeWithTag("w_prime_battery_container")
            .assertIsDisplayed()
            .getBoundsInRoot()
        assertEquals(14f, containerBounds.height.value, 1.0f)

        val badgeNode = composeTestRule.onNodeWithTag("w_prime_battery_badge").assertIsDisplayed()
        assertTrue("Badge width must be >= 28dp", badgeNode.getBoundsInRoot().width.value >= 27.5f)
        composeTestRule.onNodeWithText("75%").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-379.3")
    fun staleStateRendersPlaceholderBadgePreservingHeight() {
        val staleState = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 15.0,
            totalKj = 20.0,
            timestampMs = 10_000L,
            nowMs = 15_000L
        )
        assertTrue(staleState.isStale)
        assertEquals(null, staleState.batteryFraction)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WPrimeBatteryGaugeBar(state = staleState, showBadge = true)
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("--%").assertIsDisplayed()
        val height = composeTestRule.onNodeWithTag("w_prime_battery_container").getBoundsInRoot().height.value
        assertEquals(14f, height, 1.0f)
    }

    @Test
    @Tst("TST-UI-379.3")
    fun progressiveDisclosureAndCanonicalZoneFillColors() {
        val defaultDisabled = WPrimeBatteryState(
            remainingKj = null,
            totalKj = 20.0,
            percentage = 0,
            batteryFraction = null,
            warningLevel = WPrimeWarningLevel.NORMAL,
            batteryColor = TTColor.WPrimeBalGreen,
            isWarning = false,
            isStale = true,
            timestampMs = 0L
        )
        assertTrue(defaultDisabled.isStale)

        val now = 10_000L
        val expectedByKj = listOf(
            18.0 to TTColor.Zone1,
            13.0 to TTColor.Zone2,
            7.0 to TTColor.Zone3,
            3.5 to TTColor.Zone4,
            1.0 to TTColor.Zone5
        )
        expectedByKj.forEach { (kj, expectedColor) ->
            val state = WPrimeBatteryMath.calculateBatteryState(kj, 20.0, now, now)
            assertEquals(expectedColor, state.batteryColor)
            assertEquals(expectedColor, resolveWPrimeBatteryFillColor(state.batteryColor))
        }

        val zone1Fill = resolveWPrimeBatteryFillColor(TTColor.Zone1)
        assertEquals(TTColor.Zone1, zone1Fill)
        assertNotEquals(androidx.compose.ui.graphics.Color(0xFF4D9900), zone1Fill)

        val staleFill = resolveWPrimeBatteryFillColor(TTColor.Zone1, trackAlpha = 0.35f)
        assertEquals(TTColor.Zone1.copy(alpha = 0.35f), staleFill)
    }
}
