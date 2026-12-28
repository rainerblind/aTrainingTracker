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
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI verification for [EquipmentTabsScreen] (2-tab layout + FAB) and
 * [EquipmentSportSensorMatrix] (sticky column, sensor ordering, checkbox toggle & empty states)
 * (`REQ-UI-256`, `REQ-UI-284`, `TST-UI-215`, `TST-UI-248`, `REQ-PRO-132`, `REQ-UI-2827.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EquipmentSensorMatrixContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun sampleBike(id: Long = 1L, name: String = "Road Bike", linkedIds: List<Long> = emptyList()) =
        EquipmentItem(
            id = id,
            name = name,
            linkedDeviceIds = linkedIds,
            linkedDeviceNames = "",
            linkedSportTypeIds = emptyList(),
            linkedSportTypeNames = "",
            frameType = 3,
            stravaName = null,
            stravaId = null,
            firstUsed = null,
            lastUsed = null,
            statsData = StatsData("", "", 0, "0 km", "0 h", "0 m"),
            sportType = BSportType.BIKE
        )

    private fun mockEquipmentViewModel(): EquipmentViewModel = mockk(relaxed = true) {
        every { bikes } returns MutableStateFlow(listOf(sampleBike()))
        every { shoes } returns MutableStateFlow(emptyList())
        every { bikeSensors } returns MutableStateFlow(emptyList())
        every { shoeSensors } returns MutableStateFlow(emptyList())
        every { bikeSportTypes } returns MutableStateFlow(emptyList())
        every { runSportTypes } returns MutableStateFlow(emptyList())
        every { detailedStatsSheet } returns MutableStateFlow(null)
        every { selectedCircumferenceHistory } returns MutableStateFlow(emptyList())
        every { selectedFootPodCalibrationHistory } returns MutableStateFlow(emptyList())
        every { garageNudgeEvent } returns MutableStateFlow(null)
    }

    @Test
    @Tst("TST-UI-215", "TST-UI-248", "TST-UI-2827.4")
    fun equipmentTabsScreen_rendersTwoTabsAndUnconditionalAddFab() {
        val vm = mockEquipmentViewModel()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EquipmentTabsScreen(
                    viewModel = vm,
                    initialTab = 0,
                    onNavigateToWorkouts = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.equipment_type_bike)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_type_shoe)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_tab_sensor_matrix)).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.text_new)).assertIsDisplayed()

        // Switch to Shoes tab -> Add FAB remains visible
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_type_shoe)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.text_new)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-215", "TST-UI-248", "TST-UI-2827.4")
    fun equipmentSportSensorMatrix_ordersSensorsAndDispatchesToggleLink() {
        val toggled = mutableListOf<Triple<Long, Long, Boolean>>()
        val unsortedSensors = listOf(
            SimpleSensorInfo(20L, "Garmin Tempe", DeviceType.ENVIRONMENT),
            SimpleSensorInfo(10L, "Stages Power", DeviceType.BIKE_POWER)
        )
        val orderedSensors = EquipmentSensorOrdering.sortSensors(unsortedSensors, BSportType.BIKE)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentSportSensorMatrix(
                        items = listOf(sampleBike(id = 7L, name = "Aero Bike")),
                        sensors = orderedSensors,
                        isBike = true,
                        onToggleLink = { eqId, sId, linked -> toggled.add(Triple(eqId, sId, linked)) },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.Equipment)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Aero Bike").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stages Power").assertIsDisplayed()
        composeTestRule.onNodeWithText("Garmin Tempe").assertIsDisplayed()

        // Stages Power must be ordered left of Garmin Tempe via EquipmentSensorOrdering
        val powerLeft = composeTestRule.onNodeWithText("Stages Power").fetchSemanticsNode().boundsInRoot.left
        val tempeLeft = composeTestRule.onNodeWithText("Garmin Tempe").fetchSemanticsNode().boundsInRoot.left
        assertTrue("BIKE_POWER ($powerLeft) must appear left of ENVIRONMENT ($tempeLeft)", powerLeft < tempeLeft)

        // Toggling first checkbox links Stages Power (id = 10L) to Aero Bike (id = 7L)
        composeTestRule.onAllNodes(isToggleable())[0].performClick()
        assertEquals(listOf(Triple(7L, 10L, true)), toggled)
    }

    @Test
    @Tst("TST-UI-215", "TST-UI-2827.4")
    fun equipmentSportSensorMatrix_rendersLocalizedEmptyPlaceholders() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentSportSensorMatrix(
                        items = emptyList(),
                        sensors = listOf(SimpleSensorInfo(10L, "Stages Power", DeviceType.BIKE_POWER)),
                        isBike = true,
                        onToggleLink = { _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_no_bikes)).assertIsDisplayed()
    }
}
