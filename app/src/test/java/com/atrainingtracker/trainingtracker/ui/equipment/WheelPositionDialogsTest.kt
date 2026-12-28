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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.ui.equipment

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.editdevice.shouldShowWheelSensorGuidance
import com.atrainingtracker.trainingtracker.database.WheelPosition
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
 * Behavioral Compose UI & domain verification for [WheelPositionSelectionDialog],
 * [WheelSensorGuidanceDialog], and [WheelPosition] (`REQ-SEN-029`, `TST-SEN-029.4`,
 * `TST-SEN-032.2`, `REQ-PRO-132`, `REQ-UI-2827.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WheelPositionDialogsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-SEN-029.4", "TST-SEN-032.2", "TST-UI-2827.4")
    fun testWheelPositionEnumDefinitions() {
        assertEquals("WheelPosition must have 3 values", 3, WheelPosition.values().size)
        assertEquals(WheelPosition.FRONT, WheelPosition.fromString("FRONT"))
        assertEquals(WheelPosition.REAR, WheelPosition.fromString("REAR"))
        assertEquals(WheelPosition.UNSPECIFIED, WheelPosition.fromString("UNSPECIFIED"))
        assertEquals(WheelPosition.UNSPECIFIED, WheelPosition.fromString("invalid"))
        assertEquals(WheelPosition.UNSPECIFIED, WheelPosition.fromString(null))
        assertTrue(shouldShowWheelSensorGuidance(DeviceType.BIKE_SPEED))
        assertTrue(shouldShowWheelSensorGuidance(DeviceType.BIKE_SPEED_AND_CADENCE))
        assertFalse(shouldShowWheelSensorGuidance(DeviceType.HRM))
    }

    @Test
    @Tst("TST-SEN-029.4", "TST-UI-2827.4")
    fun wheelSensorGuidanceDialog_rendersOneAndTwoSensorCardsAndDismisses() {
        var dismissed = false
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                WheelSensorGuidanceDialog(onDismiss = { dismissed = true })
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wheel_sensor_guidance_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_guidance_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_guidance_subtitle)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_guidance_1_sensor_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_guidance_2_sensors_title))
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("wheel_sensor_guidance_got_it").performClick()
        assertTrue("Got It CTA must invoke onDismiss", dismissed)
    }

    @Test
    @Tst("TST-SEN-029.4", "TST-SEN-032.2", "TST-UI-2827.4")
    fun wheelPositionSelectionDialog_dispatchesSelectAndUnlinkCallbacks() {
        var selected: WheelPosition? = null
        var unlinked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                WheelPositionSelectionDialog(
                    equipmentName = "Road Bike",
                    sensorName = "Wahoo Speed",
                    currentPosition = WheelPosition.FRONT,
                    isLinked = true,
                    onSelectPosition = { selected = it },
                    onUnlink = { unlinked = true },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wheel_position_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_position_rear").performClick()
        assertEquals(WheelPosition.REAR, selected)

        composeTestRule.onNodeWithTag("wheel_position_unlink").performClick()
        assertTrue("Unlink CTA must invoke onUnlink", unlinked)
    }
}
