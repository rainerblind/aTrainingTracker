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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and domain tests verifying the in-app wheel sensor guidance entry point
 * in [EditDeviceDialog] (REQ-SEN-029.4, TST-SEN-029.5, ATT-7752).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditDeviceDialogWheelGuidanceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testShouldShowWheelSensorGuidance_trueOnlyForWheelAndFusedSensors() {
        assertTrue("Must show for BIKE_SPEED", shouldShowWheelSensorGuidance(DeviceType.BIKE_SPEED))
        assertTrue(
            "Must show for BIKE_SPEED_AND_CADENCE",
            shouldShowWheelSensorGuidance(DeviceType.BIKE_SPEED_AND_CADENCE)
        )
        assertTrue("Must show for ATT_FUSED", shouldShowWheelSensorGuidance(DeviceType.ATT_FUSED))
        @Suppress("DEPRECATION")
        assertTrue(
            "Must show for legacy SPEED_AND_LOCATION_ATT_FUSED",
            shouldShowWheelSensorGuidance(DeviceType.SPEED_AND_LOCATION_ATT_FUSED)
        )

        assertFalse("Must not show for HRM", shouldShowWheelSensorGuidance(DeviceType.HRM))
        assertFalse("Must not show for BIKE_CADENCE", shouldShowWheelSensorGuidance(DeviceType.BIKE_CADENCE))
        assertFalse("Must not show for BIKE_POWER", shouldShowWheelSensorGuidance(DeviceType.BIKE_POWER))
        assertFalse("Must not show for RUN_SPEED", shouldShowWheelSensorGuidance(DeviceType.RUN_SPEED))
        assertFalse("Must not show for BIKE_RADAR", shouldShowWheelSensorGuidance(DeviceType.BIKE_RADAR))
        @Suppress("DEPRECATION")
        assertFalse(
            "Must not show for ALTITUDE_FROM_PRESSURE",
            shouldShowWheelSensorGuidance(DeviceType.ALTITUDE_FROM_PRESSURE)
        )
        @Suppress("DEPRECATION")
        assertFalse(
            "Must not show for ALTITUDE_FROM_POSITION",
            shouldShowWheelSensorGuidance(DeviceType.ALTITUDE_FROM_POSITION)
        )
        @Suppress("DEPRECATION")
        assertFalse(
            "Must not show for ALTITUDE_AND_SLOPE_ATT_FUSED",
            shouldShowWheelSensorGuidance(DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED)
        )
        assertFalse("Must not show for ENVIRONMENT", shouldShowWheelSensorGuidance(DeviceType.ENVIRONMENT))
        assertFalse("Must not show for CLOCK", shouldShowWheelSensorGuidance(DeviceType.CLOCK))
    }

    @Test
    fun testWheelSensorGuidanceCard_rendersTitleSubtitleAndDispatchesOnShowGuidance() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var guidanceRequested = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WheelSensorGuidanceCard(onShowGuidance = { guidanceRequested = true })
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.equipment_guidance_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_guidance_subtitle)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_device_wheel_guidance_card")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue("Clicking WheelSensorGuidanceCard must invoke onShowGuidance", guidanceRequested)
    }
}
