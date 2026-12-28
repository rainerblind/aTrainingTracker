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
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.trainingtracker.database.WheelPosition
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
 * Behavioral Compose UI verification for Wheel Position cell badging, dimensions,
 * wheel position modal dispatch, and guidance sheet entry point in [EquipmentSportSensorMatrix]
 * (`REQ-SEN-029`, `TST-SEN-029.3`, `REQ-PRO-132`, `REQ-UI-2827.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EquipmentSensorMatrixWheelPositionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-SEN-029.3", "TST-UI-2827.4")
    fun testSensorColumnWidthEnforces88dpRule84() {
        assertEquals("SENSOR_COLUMN_WIDTH must be exactly 88.dp", 88.dp, SENSOR_COLUMN_WIDTH)
    }

    @Test
    @Tst("TST-SEN-029.3", "TST-UI-2827.4")
    fun equipmentSportSensorMatrix_rendersFrontRearBadgesAndDispatchesWheelSelection() {
        val frontSensor = SimpleSensorInfo(10L, "Wahoo Front", DeviceType.BIKE_SPEED)
        val rearSensor = SimpleSensorInfo(20L, "Sigma Rear", DeviceType.BIKE_SPEED_AND_CADENCE)
        val bike = EquipmentItem(
            id = 5L,
            name = "Gravel Bike",
            linkedDeviceIds = listOf(10L, 20L),
            linkedDeviceNames = "Wahoo Front, Sigma Rear",
            linkedSportTypeIds = emptyList(),
            linkedSportTypeNames = "",
            frameType = 2,
            stravaName = null,
            stravaId = null,
            firstUsed = null,
            lastUsed = null,
            statsData = StatsData("", "", 0, "0 km", "0 h", "0 m"),
            linkedDeviceWheelPositions = mapOf(
                10L to WheelPosition.FRONT,
                20L to WheelPosition.REAR
            ),
            sportType = BSportType.BIKE
        )
        var capturedSelection: Triple<Long, Long, WheelPosition>? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentSportSensorMatrix(
                        items = listOf(bike),
                        sensors = listOf(frontSensor, rearSensor),
                        isBike = true,
                        onToggleLink = { _, _, _ -> },
                        onSetWheelPosition = { eqId, sId, pos, _ ->
                            capturedSelection = Triple(eqId, sId, pos)
                        },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wheel_position_badge_5_10", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wheel_position_badge_5_10")) and
                hasText(context.getString(R.string.equipment_wheel_position_front_badge)),
            useUnmergedTree = true
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_position_badge_5_20", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wheel_position_badge_5_20")) and
                hasText(context.getString(R.string.equipment_wheel_position_rear_badge)),
            useUnmergedTree = true
        ).assertIsDisplayed()

        // Clicking first wheel speed sensor checkbox opens WheelPositionSelectionDialog
        composeTestRule.onAllNodes(isToggleable())[0].performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wheel_position_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_position_rear").performClick()
        composeTestRule.waitForIdle()

        assertEquals(Triple(5L, 10L, WheelPosition.REAR), capturedSelection)
    }
}
