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
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Visual design, column dimensions, and behavioral Compose UI verification for
 * [EquipmentSportSensorMatrix] (`REQ-UI-263`, `REQ-UI-288`, `TST-UI-222`, `REQ-PRO-132`, `REQ-UI-2827.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EquipmentSensorMatrixScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-222", "TST-UI-2827.4")
    fun testMetricsAndConstantsContract() {
        assertEquals("STICKY_COLUMN_WIDTH must be 184.dp", 184.dp, STICKY_COLUMN_WIDTH)
        assertEquals("SENSOR_COLUMN_WIDTH must be 88.dp", 88.dp, SENSOR_COLUMN_WIDTH)
        assertEquals("ROW_HEIGHT must be 56.dp", 56.dp, ROW_HEIGHT)
        assertEquals("SECTION_HEADER_HEIGHT must be 36.dp", 36.dp, SECTION_HEADER_HEIGHT)
        assertEquals("HEADER_ROW_HEIGHT must be 60.dp", 60.dp, HEADER_ROW_HEIGHT)
    }

    @Test
    @Tst("TST-UI-222", "TST-UI-2827.4")
    fun equipmentSportSensorMatrix_rendersHeaderRetiredStateAndGuidanceSheet() {
        val emptyStats = StatsData("", "", 0, "0 km", "0 h", "0 m")
        val bikes = listOf(
            EquipmentItem(
                id = 1L,
                name = "Endurance Carbon Gravel Bike 2026",
                linkedDeviceIds = emptyList(),
                linkedDeviceNames = "",
                linkedSportTypeIds = emptyList(),
                linkedSportTypeNames = "",
                frameType = 2,
                stravaName = null,
                stravaId = null,
                isRetired = false,
                firstUsed = null,
                lastUsed = null,
                statsData = emptyStats,
                sportType = BSportType.BIKE
            ),
            EquipmentItem(
                id = 2L,
                name = "Retired Winter Trainer",
                linkedDeviceIds = emptyList(),
                linkedDeviceNames = "",
                linkedSportTypeIds = emptyList(),
                linkedSportTypeNames = "",
                frameType = 3,
                stravaName = null,
                stravaId = null,
                isRetired = true,
                firstUsed = null,
                lastUsed = null,
                statsData = emptyStats,
                sportType = BSportType.BIKE
            )
        )
        val sensors = listOf(SimpleSensorInfo(10L, "Stages Power", DeviceType.BIKE_POWER))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentSportSensorMatrix(
                        items = bikes,
                        sensors = sensors,
                        isBike = true,
                        onToggleLink = { _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.Equipment)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Endurance Carbon Gravel Bike 2026").assertIsDisplayed()
        composeTestRule.onNodeWithText("Retired Winter Trainer").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_retired)).assertIsDisplayed()

        // Tapping the guidance button opens WheelSensorGuidanceDialog
        composeTestRule.onNodeWithTag("matrix_guidance_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wheel_sensor_guidance_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_sensor_guidance_got_it").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wheel_sensor_guidance_dialog").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-222", "TST-UI-2827.4")
    fun equipmentSportSensorMatrix_shoesMatrixOmitsWheelGuidanceButton() {
        val shoe = EquipmentItem(
            id = 3L,
            name = "Tempo Shoe",
            linkedDeviceIds = emptyList(),
            linkedDeviceNames = "",
            linkedSportTypeIds = emptyList(),
            linkedSportTypeNames = "",
            frameType = 0,
            stravaName = null,
            stravaId = null,
            firstUsed = null,
            lastUsed = null,
            statsData = StatsData("", "", 0, "0 km", "0 h", "0 m"),
            sportType = BSportType.RUN
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentSportSensorMatrix(
                        items = listOf(shoe),
                        sensors = listOf(SimpleSensorInfo(11L, "Stryd Pod", DeviceType.RUN_SPEED)),
                        isBike = false,
                        onToggleLink = { _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Tempo Shoe").assertIsDisplayed()
        composeTestRule.onNodeWithTag("matrix_guidance_button").assertDoesNotExist()
    }
}
