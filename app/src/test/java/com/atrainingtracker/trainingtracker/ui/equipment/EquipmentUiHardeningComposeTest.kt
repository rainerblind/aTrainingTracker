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

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI and `Rule 8.5` visual verification suite for `ATT-10268`
 * (`REQ-UI-2817.3`, `REQ-UI-2817.4`, `TST-UI-2817.3`, `TST-UI-2817.4`):
 * - Canonical M3 confirmation dialog guarding `WheelChartResetBaselineButton`
 * - Hiding wheel circumference chart/reset section on unsaved bikes (`id <= 0`) or null callback
 * - Non-blank trimmed equipment name validation in `EditEquipmentDialog`
 * - `conflictHints` forwarding in both `EquipmentSportSensorMatrix` and `EquipmentSensorMatrixScreen`
 * - Multi-theme (`Light`/`Dark`/`AMOLED`) and `360 dp` `130%` stress-locale (`de`, `pl`) PNGs
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h1100dp-xxhdpi")
class EquipmentUiHardeningComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private val frontSpeedSensor = SimpleSensorInfo(10L, "Wahoo Front", DeviceType.BIKE_SPEED)
    private val rearSpeedSensor = SimpleSensorInfo(20L, "Sigma Rear", DeviceType.BIKE_SPEED_AND_CADENCE)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun emptyStats(name: String = "Bike") = StatsData(
        primaryTitle = name,
        secondaryTitle = "Total",
        totalWorkouts = 0,
        totalDistanceWithUnits = "0 km",
        timeWithUnits = "0 h",
        totalAscentWithUnits = "0 m"
    )

    private fun sampleBike(
        id: Long,
        name: String,
        linkedIds: List<Long> = emptyList(),
        wheelPositions: Map<Long, WheelPosition> = emptyMap()
    ) = EquipmentItem(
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
        statsData = emptyStats(name),
        linkedDeviceWheelPositions = wheelPositions,
        sportType = BSportType.BIKE
    )

    private fun sampleHistory(): List<WheelCircumferenceRecord> = listOf(
        WheelCircumferenceRecord(1, 5, 1_700_000_000_000L, WheelPosition.FRONT, 2136),
        WheelCircumferenceRecord(2, 5, 1_700_086_400_000L, WheelPosition.REAR, 2124)
    )

    @Test
    @Tst("TST-UI-2817.3")
    fun wheelChartResetButton_requiresConfirmationAndCancelSkipsReset_tstUi2817_3() {
        var resetCalls = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.padding(16.dp)) {
                    WheelCircumferenceHistoryChart(
                        historyRecords = sampleHistory(),
                        onResetBaseline = { resetCalls++ }
                    )
                }
            }
        }

        // Initial tap opens canonical M3 confirmation dialog without executing reset
        composeTestRule.onNodeWithTag("wheel_circumference_reset_baseline_button").performClick()
        assertEquals(0, resetCalls)
        composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.equipment_tpms_reset_baseline_confirm_title)
        ).assertIsDisplayed()

        // Cancel dismisses dialog with 0 resets
        composeTestRule.onNodeWithTag("wheel_circumference_reset_cancel_button").performClick()
        assertEquals(0, resetCalls)
        composeTestRule.onAllNodesWithTag("wheel_circumference_reset_confirm_dialog").assertCountEquals(0)

        // Reopen and confirm invokes onResetBaseline exactly once
        composeTestRule.onNodeWithTag("wheel_circumference_reset_baseline_button").performClick()
        composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_button").performClick()
        assertEquals(1, resetCalls)
        composeTestRule.onAllNodesWithTag("wheel_circumference_reset_confirm_dialog").assertCountEquals(0)
    }

    @Test
    @Tst("TST-UI-2817.3")
    fun editEquipmentDialog_hidesWheelChartForUnsavedNewBikeOrNullCallback_tstUi2817_3() {
        val unsavedBike = sampleBike(id = -1L, name = "")
        val savedBikeWithoutCallback = sampleBike(id = 42L, name = "Road Bike")
        val savedBikeWithCallback = sampleBike(id = 43L, name = "Gravel Bike")
        val dummyFootPod = listOf(
            FootPodCalibrationRecord(1L, 99L, 42L, 1_000L, 1.02, FootPodCalibrationSource.ONLINE_GNSS)
        )
        var mode by mutableIntStateOf(0)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                when (mode) {
                    0 -> EditEquipmentDialog(
                        item = unsavedBike,
                        availableSensors = listOf(frontSpeedSensor),
                        availableSportTypes = emptyList(),
                        historyRecords = sampleHistory(),
                        footPodHistoryRecords = dummyFootPod,
                        onResetBaseline = {},
                        onConfirm = {},
                        onDismiss = {}
                    )
                    1 -> EditEquipmentDialog(
                        item = savedBikeWithoutCallback,
                        availableSensors = listOf(frontSpeedSensor),
                        availableSportTypes = emptyList(),
                        historyRecords = sampleHistory(),
                        footPodHistoryRecords = dummyFootPod,
                        onResetBaseline = null,
                        onConfirm = {},
                        onDismiss = {}
                    )
                    else -> EditEquipmentDialog(
                        item = savedBikeWithCallback,
                        availableSensors = listOf(frontSpeedSensor),
                        availableSportTypes = emptyList(),
                        historyRecords = sampleHistory(),
                        onResetBaseline = {},
                        onConfirm = {},
                        onDismiss = {}
                    )
                }
            }
        }

        // Case 0: Unsaved bike (id = -1) hides wheel chart and does NOT fall through to shoe foot-pod chart
        composeTestRule.onAllNodesWithTag("wheel_circumference_history_chart").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("wheel_circumference_reset_baseline_button").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("foot_pod_calibration_history_chart").assertCountEquals(0)

        // Case 1: Saved bike with onResetBaseline == null hides wheel chart and never falls through to shoe chart
        composeTestRule.runOnUiThread { mode = 1 }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("wheel_circumference_history_chart").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("foot_pod_calibration_history_chart").assertCountEquals(0)

        // Case 2: Saved bike with non-null onResetBaseline renders wheel chart and reset button
        composeTestRule.runOnUiThread { mode = 2 }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wheel_circumference_history_chart").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_circumference_reset_baseline_button").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2817.4")
    fun editEquipmentDialog_disablesSaveForBlankNamesAndTrimsOnConfirm_tstUi2817_4() {
        val newBike = sampleBike(id = -1L, name = "")
        var confirmed: EquipmentItem? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EditEquipmentDialog(
                    item = newBike,
                    availableSensors = emptyList(),
                    availableSportTypes = emptyList(),
                    onConfirm = { confirmed = it },
                    onDismiss = {}
                )
            }
        }

        val saveButton = composeTestRule.onNodeWithText(context.getString(R.string.save))
        val nameField = composeTestRule.onNodeWithTag("edit_equipment_name_field")

        // Initially blank -> Save MUST be disabled
        saveButton.assertIsNotEnabled()

        // Whitespace-only -> Save remains disabled and shows localized validation hint
        nameField.performTextInput("   ")
        saveButton.assertIsNotEnabled()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_name_required)).assertIsDisplayed()

        // Valid name with outer spaces -> Save enables and trims before calling onConfirm
        nameField.performTextClearance()
        nameField.performTextInput("  Canyon Grail  ")
        saveButton.assertIsEnabled()
        saveButton.performClick()

        assertNotNull("onConfirm must fire for valid trimmed name", confirmed)
        assertEquals("Canyon Grail", confirmed!!.name)
    }

    @Test
    @Tst("TST-UI-2817.4")
    fun equipmentMatrixScreens_passConflictHintsToWheelPositionDialog_tstUi2817_4() {
        val bikeWithFront = sampleBike(
            id = 5L,
            name = "Endurance Road",
            linkedIds = listOf(10L),
            wheelPositions = mapOf(10L to WheelPosition.FRONT)
        )
        val sensors = listOf(frontSpeedSensor, rearSpeedSensor)
        val expectedConflict = context.getString(R.string.equipment_wheel_position_conflict_swap, "Wahoo Front")
        var showCombined by mutableIntStateOf(0)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                if (showCombined == 0) {
                    EquipmentSportSensorMatrix(
                        items = listOf(bikeWithFront),
                        sensors = sensors,
                        isBike = true,
                        onToggleLink = { _, _, _ -> },
                        onSetWheelPosition = { _, _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                } else {
                    EquipmentSensorMatrixScreen(
                        bikes = listOf(bikeWithFront),
                        shoes = emptyList(),
                        bikeSensors = sensors,
                        onToggleLink = { _, _, _ -> },
                        onSetWheelPosition = { _, _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }

        // 1. Live EquipmentSportSensorMatrix (used by DevicesTabbedScreen)
        composeTestRule.onAllNodesWithTag("wheel_position_badge_5_10", useUnmergedTree = true).assertCountEquals(1)
        composeTestRule.onNodeWithText("Sigma Rear").assertIsDisplayed()
        composeTestRule.onAllNodes(isToggleable())[1].performClick()
        composeTestRule.onNodeWithTag("wheel_position_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_position_front_conflict", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains(expectedConflict)
        composeTestRule.onNodeWithTag("wheel_position_cancel").performClick()

        // 2. Combined EquipmentSensorMatrixScreen
        composeTestRule.runOnUiThread { showCombined = 1 }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodes(isToggleable())[1].performClick()
        composeTestRule.onNodeWithTag("wheel_position_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_position_front_conflict", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains(expectedConflict)
    }

    @Test
    @Tst("TST-UI-2817.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h740dp-xhdpi")
    fun captureRule85VisualEvidence_de360dpFontScale13xResetConfirmDialog_tstUi2817_3() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("Att10268DeResetConfirmRoot")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("DE 360dp 1.3x AMOLED", style = MaterialTheme.typography.titleMedium)
                            WheelCircumferenceHistoryChart(
                                historyRecords = sampleHistory(),
                                onResetBaseline = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("wheel_circumference_reset_baseline_button").performClick()
        composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_dialog").assertIsDisplayed()

        val confirmBounds = composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_button")
            .getUnclippedBoundsInRoot()
        val cancelBounds = composeTestRule.onNodeWithTag("wheel_circumference_reset_cancel_button")
            .getUnclippedBoundsInRoot()
        assertTrue("DE confirm button must fit within 360.dp", confirmBounds.right <= 360.dp)
        assertTrue("DE cancel button must fit within 360.dp", cancelBounds.right <= 360.dp)

        val bmp = composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_dialog")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10268/screenshots/ATT-10268_reset_confirm_de_amoled_360dp_13x.png"
        )
        assertTrue("DE 360dp 1.3x reset confirm PNG must exist", outFile.exists() && outFile.length() > 1000L)
    }

    @Test
    @Tst("TST-UI-2817.3")
    @Config(sdk = [34], qualifiers = "pl-rPL-w360dp-h740dp-xhdpi")
    fun captureRule85VisualEvidence_pl360dpFontScale13xResetConfirmDialog_tstUi2817_3() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("Att10268PlResetConfirmRoot")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("PL 360dp 1.3x Light", style = MaterialTheme.typography.titleMedium)
                            WheelCircumferenceHistoryChart(
                                historyRecords = sampleHistory(),
                                onResetBaseline = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("wheel_circumference_reset_baseline_button").performClick()
        composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_dialog").assertIsDisplayed()

        val confirmBounds = composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_button")
            .getUnclippedBoundsInRoot()
        val cancelBounds = composeTestRule.onNodeWithTag("wheel_circumference_reset_cancel_button")
            .getUnclippedBoundsInRoot()
        assertTrue("PL confirm button must fit within 360.dp", confirmBounds.right <= 360.dp)
        assertTrue("PL cancel button must fit within 360.dp", cancelBounds.right <= 360.dp)

        val bmp = composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_dialog")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10268/screenshots/ATT-10268_reset_confirm_pl_light_360dp_13x.png"
        )
        assertTrue("PL 360dp 1.3x reset confirm PNG must exist", outFile.exists() && outFile.length() > 1000L)
    }

    @Test
    @Tst("TST-UI-2817.4")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    fun captureRule85VisualEvidence_deEditNewBikeValidation_tstUi2817_4() {
        val newBike = sampleBike(id = -1L, name = "")

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    EditEquipmentDialog(
                        item = newBike,
                        availableSensors = listOf(frontSpeedSensor, rearSpeedSensor),
                        availableSportTypes = emptyList(),
                        historyRecords = sampleHistory(),
                        onResetBaseline = {},
                        onConfirm = {},
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("edit_equipment_name_field").performTextInput(" ")
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_name_required)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.save)).assertIsNotEnabled()
        composeTestRule.onAllNodesWithTag("wheel_circumference_history_chart").assertCountEquals(0)

        val sheetBmp = composeTestRule.onNode(isDialog())
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = sheetBmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10268/screenshots/ATT-10268_edit_new_bike_validation_de_dark_360dp.png"
        )
        assertTrue("DE edit new bike validation PNG must exist", outFile.exists() && outFile.length() > 1000L)
    }

    @Test
    @Tst("TST-UI-2817.4")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    fun captureRule85VisualEvidence_deMatrixConflictHints_tstUi2817_4() {
        val bikeWithFront = sampleBike(
            id = 5L,
            name = "Endurance Road",
            linkedIds = listOf(10L),
            wheelPositions = mapOf(10L to WheelPosition.FRONT)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.width(360.dp)
                ) {
                    EquipmentSportSensorMatrix(
                        items = listOf(bikeWithFront),
                        sensors = listOf(frontSpeedSensor, rearSpeedSensor),
                        isBike = true,
                        onToggleLink = { _, _, _ -> },
                        onSetWheelPosition = { _, _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }

        composeTestRule.onAllNodes(isToggleable())[1].performClick()
        composeTestRule.onNodeWithTag("wheel_position_dialog").assertIsDisplayed()

        val conflictBmp = composeTestRule.onNodeWithTag("wheel_position_dialog")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = conflictBmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10268/screenshots/ATT-10268_matrix_conflict_de_light_360dp.png"
        )
        assertTrue("DE matrix conflict PNG must exist", outFile.exists() && outFile.length() > 1000L)
    }
}
