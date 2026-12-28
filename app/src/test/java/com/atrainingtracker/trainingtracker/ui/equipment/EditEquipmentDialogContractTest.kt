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

package com.atrainingtracker.trainingtracker.ui.equipment

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI verification for [EditEquipmentDialog] sport-compatible sensor
 * filtering (`REQ-UI-256`, `TST-UI-230`, `REQ-PRO-132`, `REQ-UI-2827.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditEquipmentDialogContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val mixedSensors = listOf(
        SimpleSensorInfo(1L, "Stages Power", DeviceType.BIKE_POWER),
        SimpleSensorInfo(2L, "Wahoo Speed", DeviceType.BIKE_SPEED),
        SimpleSensorInfo(3L, "Stryd Footpod", DeviceType.RUN_SPEED),
        SimpleSensorInfo(4L, "Garmin Tempe", DeviceType.ENVIRONMENT),
        SimpleSensorInfo(5L, "Polar H10", DeviceType.HRM),
        SimpleSensorInfo(6L, "ATT Fused", DeviceType.ATT_FUSED)
    )

    private fun sampleItem(isBike: Boolean): EquipmentItem = EquipmentItem(
        id = if (isBike) 10L else 20L,
        name = if (isBike) "Road Bike" else "Daily Trainer",
        linkedDeviceIds = emptyList(),
        linkedDeviceNames = "",
        linkedSportTypeIds = emptyList(),
        linkedSportTypeNames = "",
        frameType = if (isBike) 3 else 0,
        stravaName = null,
        stravaId = null,
        isRetired = false,
        firstUsed = null,
        lastUsed = null,
        statsData = StatsData("", "", 0, "0 km", "0 h", "0 m"),
        sportType = if (isBike) BSportType.BIKE else BSportType.RUN
    )

    @Test
    @Tst("TST-UI-230", "TST-UI-2827.4")
    fun editEquipmentDialog_forBike_displaysBikeAndSharedSensorsOnly() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EditEquipmentDialog(
                    item = sampleItem(isBike = true),
                    availableSensors = mixedSensors,
                    availableSportTypes = emptyList(),
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_field").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_4").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_3").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_5").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_6").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-230", "TST-UI-2827.4")
    fun editEquipmentDialog_forShoe_displaysRunAndSharedSensorsOnly() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EditEquipmentDialog(
                    item = sampleItem(isBike = false),
                    availableSensors = mixedSensors,
                    availableSportTypes = emptyList(),
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_field").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_3").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_4").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_2").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_5").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_6").assertDoesNotExist()
    }
}
