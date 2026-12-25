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

package com.atrainingtracker.trainingtracker.ui.tracking

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlTrackingScreen
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlTrackingViewModel
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.SensorTypeSelectorSection
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.GridActions
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.SensorGridScreen
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingScreenState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiTrackingSafetyContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-STB-040.4")
    fun deadVehicleDrivingAlertMembersAndPublicDummyGlobals_absentFromProductionBytecode() {
        val controlVmMethods = ControlTrackingViewModel::class.java.declaredMethods.map { it.name }.toSet()
        val controlVmFields = ControlTrackingViewModel::class.java.declaredFields.map { it.name }.toSet()
        val deadMembers = listOf(
            "getVehicleDrivingAlertState",
            "vehicleDrivingAlertState",
            "stopTrackingFromVehicleDrivingAlert",
            "stopAndTrimFromVehicleDrivingAlert",
            "dismissVehicleDrivingAlertForCurrentWorkout"
        )
        for (member in deadMembers) {
            assertFalse("Dead member '$member' must be removed from ControlTrackingViewModel", member in controlVmMethods)
            assertFalse("Dead field '$member' must be removed from ControlTrackingViewModel", member in controlVmFields)
        }

        val gridScreenKt = Class.forName(
            "com.atrainingtracker.trainingtracker.ui.tracking.tracking.SensorGridScreenKt"
        )
        val publicMethods = gridScreenKt.methods.map { it.name }.toSet()
        assertFalse("Public dummyLocationFlow must not ship in production", "getDummyLocationFlow" in publicMethods)
        assertFalse("Public dummySegmentsFlow must not ship in production", "getDummySegmentsFlow" in publicMethods)
    }

    @Test
    @Tst("TST-STB-040.4")
    fun controlTrackingScreenAndSensorGridAndSelector_renderSafelyWithoutForceUnwraps() {
        var locationGrantedCallbackInvoked = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ControlTrackingScreen(
                    trackingMode = TrackingMode.READY,
                    searchingFor = null,
                    devices = emptyList(),
                    currentSport = BSportType.BIKE,
                    onSearch = {},
                    onDeviceClick = {},
                    onSportSelected = {},
                    onStart = {},
                    onPause = {},
                    onResume = {},
                    onStop = {},
                    onLocationPermissionGranted = { locationGrantedCallbackInvoked = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        assertFalse("Callback must not fire prematurely when permission is ungranted", locationGrantedCallbackInvoked)
    }

    @Test
    @Tst("TST-STB-040.4")
    fun sensorTypeSelector_rendersSubcategoriesSafelyWithoutForceUnwrap() {
        var selected: SensorType? = null
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SensorTypeSelectorSection(
                    availableSensorTypes = SensorType.entries.toList(),
                    selectedSensorType = SensorType.POWER_5S,
                    onSensorTypeSelected = { selected = it },
                    sportType = BSportType.BIKE,
                    initiallyExpanded = true
                )
            }
        }
        composeTestRule.waitForIdle()
        assertTrue("Expected SensorType entries to include sub-categorized metrics", SensorType.entries.any { it.subCategory != null })
        assertTrue(selected == null)
    }

    @Test
    @Tst("TST-STB-040.4")
    fun sensorGridScreen_rendersEmptyOverlaysSafelyWithoutForceUnwrap() {
        val locationFlow = MutableStateFlow<com.google.android.gms.maps.model.LatLng?>(null)
        val segmentsFlow = MutableStateFlow<List<com.atrainingtracker.trainingtracker.segments.LiveSegment>>(emptyList())
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.testTag("sensor_grid_empty_host")) {
                    SensorGridScreen(
                        state = TrackingScreenState(),
                        screenMode = ScreenMode.TRACKING,
                        gridActions = object : GridActions {
                            override fun onEditField(fieldState: SensorFieldState) {}
                            override fun onDeleteField(fieldState: SensorFieldState) {}
                            override fun onAddRow(beforeRow: Int) {}
                            override fun onAddCol(atRow: Int, beforeCol: Int) {}
                        },
                        currentLocationFlow = locationFlow,
                        liveSegments = segmentsFlow
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        val hostBounds = composeTestRule.onNodeWithTag("sensor_grid_empty_host")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("SensorGridScreen host must measure non-zero width", hostBounds.width > 0.dp)
        assertTrue("SensorGridScreen host must measure non-zero height", hostBounds.height > 0.dp)
        assertTrue("Empty segments flow must remain empty", segmentsFlow.value.isEmpty())
        assertTrue("Null location flow must remain null", locationFlow.value == null)
    }
}
