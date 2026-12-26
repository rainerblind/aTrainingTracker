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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI test verifying reactive in-place refresh of
 * [WheelCircumferenceHistoryChart] inside [EquipmentTabsScreen] / [EditEquipmentDialog]
 * without closing/reopening the dialog and immediate clear on bike switch (`REQ-SEN-038.3`, `TST-SEN-038.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h1200dp-xxhdpi")
@OptIn(ExperimentalCoroutinesApi::class)
class EquipmentTabsCircumferenceRefreshUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var dbHelper: EquipmentDbHelper
    private lateinit var repository: EquipmentRepository
    private lateinit var viewModel: EquipmentViewModel

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        EquipmentDbHelper.resetForTesting()
        EquipmentRepository.resetForTesting()
        DevicesDatabaseManager.resetForTesting()

        dbHelper = EquipmentDbHelper.getInstance(context)
        repository = EquipmentRepository(context, dbHelper = dbHelper)
        viewModel = EquipmentViewModel(
            application = context as Application,
            equipmentRepository = repository,
            ioDispatcher = UnconfinedTestDispatcher()
        )
    }

    @After
    fun tearDown() {
        EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        DevicesDatabaseManager.resetForTesting()
    }

    // REQ-SEN-038.3 / TST-SEN-038.3: EquipmentTabsScreen refreshes WheelCircumferenceHistoryChart reactively in-place without closing/reopening dialog and clears cleanly when switching bikes
    @Test
    @Tst("TST-SEN-038.3")
    fun testEquipmentTabsScreen_refreshesWheelChartInPlaceAndClearsOnBikeSwitch_tstSen038_3() {
        val bikeAId = dbHelper.addEquipment("Gravel Racer", 2, emptyList())
        val bikeBId = dbHelper.addEquipment("Aero Road", 3, emptyList())
        viewModel.loadEquipment()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EquipmentTabsScreen(
                    viewModel = viewModel,
                    initialTab = 0,
                    onNavigateToWorkouts = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Open EditEquipmentDialog for Bike A -> initially empty history state
        composeTestRule.onNodeWithText("Gravel Racer").performClick()
        composeTestRule.waitForIdle()

        val emptyText = context.getString(R.string.equipment_tpms_no_history)
        composeTestRule.onNodeWithText(emptyText).performScrollTo().assertIsDisplayed()

        // 2. Persist Front & Rear circumference history while EditEquipmentDialog stays open -> chart updates reactively in-place!
        repository.addCircumferenceHistory(bikeAId, 1_700_000_001_000L, WheelPosition.FRONT, 2145)
        repository.addCircumferenceHistory(bikeAId, 1_700_000_002_000L, WheelPosition.REAR, 2138)
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithText(emptyText).assertCountEquals(0)
        composeTestRule
            .onNodeWithText(context.getString(R.string.equipment_tpms_front_legend))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(context.getString(R.string.equipment_tpms_rear_legend))
            .performScrollTo()
            .assertIsDisplayed()

        // 3. Tap "Just Pumped Tires (Reset Baseline)" -> confirm canonical M3 AlertDialog (REQ-UI-2817.3, REQ-SEN-036.4)
        composeTestRule
            .onNodeWithTag("wheel_circumference_reset_baseline_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_circumference_reset_confirm_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, repository.getCircumferenceHistory(bikeAId).size)
        assertEquals(0, repository.getCircumferenceHistory(bikeBId).size)

        // 4. Dismiss Bike A dialog and open Bike B -> Bike B immediately renders empty state (never Bike A's chart)
        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Aero Road").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(emptyText).performScrollTo().assertIsDisplayed()
    }

    // REQ-SEN-038.3 / TST-SEN-038.3 (Stage 6 Bounce 1/5): Screen disposal clears active Activity-scoped circumference observer
    @Test
    @Tst("TST-SEN-038.3")
    fun testEquipmentTabsScreen_disposalClearsActiveCircumferenceObserver_tstSen038_3() {
        val bikeId = dbHelper.addEquipment("Disposal Test Bike", 2, emptyList())
        repository.addCircumferenceHistory(bikeId, 1_700_000_001_000L, WheelPosition.FRONT, 2140)
        viewModel.loadEquipment()

        var showScreen by mutableStateOf(true)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                if (showScreen) {
                    EquipmentTabsScreen(
                        viewModel = viewModel,
                        initialTab = 0,
                        onNavigateToWorkouts = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Open EditEquipmentDialog for the bike -> Activity-scoped ViewModel actively observes bikeId
        composeTestRule.onNodeWithText("Disposal Test Bike").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, viewModel.selectedCircumferenceHistory.value.size)

        // Dispose EquipmentTabsScreen while dialog is still open -> DisposableEffect clears observedHistoryEquipmentId
        composeTestRule.runOnUiThread { showScreen = false }
        composeTestRule.waitForIdle()
        assertTrue(
            "Disposing EquipmentTabsScreen must clear selectedCircumferenceHistory",
            viewModel.selectedCircumferenceHistory.value.isEmpty()
        )

        // Subsequent circumference writes must NOT repopulate the detached Activity-scoped ViewModel
        repository.addCircumferenceHistory(bikeId, 1_700_000_002_000L, WheelPosition.REAR, 2132)
        composeTestRule.waitForIdle()
        assertTrue(
            "Subsequent circumferenceHistoryChanged events must not reload disposed screen observer",
            viewModel.selectedCircumferenceHistory.value.isEmpty()
        )
    }

    // REQ-SEN-040.5 / TST-SEN-040.5: EquipmentTabsScreen loads & displays WheelCircumferenceHistoryChart for Strava BSportType.BIKE with frameType == 0 while hiding for BSportType.RUN shoe
    @Test
    @Tst("TST-SEN-040.5")
    fun testEquipmentTabsScreen_observesAndRendersChartForStravaFrameZeroBikeAndHidesForShoe_tstSen040_5() {
        // Insert a Strava-synced bike with SPORT_TYPE = BIKE and FRAME_TYPE = 0 directly into SQLite
        val cv = android.content.ContentValues().apply {
            put(EquipmentDbHelper.NAME, "Strava Bike Frame0")
            put(EquipmentDbHelper.SPORT_TYPE, com.atrainingtracker.banalservice.BSportType.BIKE.name)
            put(EquipmentDbHelper.FRAME_TYPE, 0)
            put(EquipmentDbHelper.STRAVA_ID, "b123456")
            put(EquipmentDbHelper.STRAVA_NAME, "Strava Bike Frame0")
            put(EquipmentDbHelper.RETIRED, 0)
        }
        val frameZeroBikeId = dbHelper.writableDatabase.insert(EquipmentDbHelper.EQUIPMENT, null, cv)
        assertTrue(frameZeroBikeId > 0L)
        repository.addCircumferenceHistory(frameZeroBikeId, 1_700_000_005_000L, WheelPosition.REAR, 2155)

        val shoeId = dbHelper.addEquipment("Daily Trainer Shoe", 0, emptyList())
        assertTrue(shoeId > 0L)
        viewModel.loadEquipment()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EquipmentTabsScreen(
                    viewModel = viewModel,
                    initialTab = 0,
                    onNavigateToWorkouts = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Open Strava bike with frameType == 0 -> EquipmentTabsScreen MUST observe history and render Rear legend
        composeTestRule.onNodeWithText("Strava Bike Frame0").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, viewModel.selectedCircumferenceHistory.value.size)
        composeTestRule
            .onNodeWithText(context.getString(R.string.equipment_tpms_rear_legend))
            .performScrollTo()
            .assertIsDisplayed()

        // Close bike dialog, switch to Shoe tab, open shoe (frameType == 0, BSportType.RUN) -> chart MUST stay hidden
        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_type_shoe)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Daily Trainer Shoe").performClick()
        composeTestRule.waitForIdle()
        assertTrue("Opening a shoe must clear/skip circumference observation", viewModel.selectedCircumferenceHistory.value.isEmpty())
        composeTestRule.onAllNodesWithText(context.getString(R.string.equipment_tpms_rear_legend)).assertCountEquals(0)
    }
}
