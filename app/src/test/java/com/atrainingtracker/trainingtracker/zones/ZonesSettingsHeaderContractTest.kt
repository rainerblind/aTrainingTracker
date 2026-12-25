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

package com.atrainingtracker.trainingtracker.zones

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.HrMethod
import com.atrainingtracker.trainingtracker.ui.settings.ZoneCalculatorStateHolder
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZoneSettingsScreen
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI contract test for [ZoneSettingsScreen] header row
 * (`REQ-UI-378`, `REQ-UI-385`, `TST-UI-348`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ZonesSettingsHeaderContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
    }

    @Test
    @Tst("TST-UI-348", "TST-GEO-004.4")
    fun testHeaderUsesCompactCalculateIconButtonAndOmitsRemovedControls() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneSettingsScreen(initialTab = 0)
            }
        }
        composeTestRule.waitForIdle()

        val titleText = context.getString(R.string.title_edit_zones)
        val calcDesc = context.getString(R.string.zone_calc_button)
        val historyDesc = context.getString(R.string.zone_history_action_history)
        composeTestRule.onNodeWithText(titleText).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(calcDesc).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(historyDesc).assertIsDisplayed()

        // Removed header actions & status chips must not be rendered (REQ-UI-385.2)
        val removedLabels = listOf(
            context.getString(R.string.reset_to_defaults),
            context.getString(R.string.zone_calc_status_customized),
            context.getString(R.string.zone_calc_status_calculated),
            context.getString(R.string.athlete_weight_title)
        )
        for (label in removedLabels) {
            assertEquals(
                "Removed header element '$label' must not render on HR tab",
                0,
                composeTestRule.onAllNodesWithText(label).fetchSemanticsNodes().size
            )
        }
    }

    @Test
    @Tst("TST-UI-348", "TST-GEO-004.4")
    fun testZoneCalculatorStateHolderPreservesPowerAndHeartRateContracts() {
        // Verify Power calculator state holder contract (REQ-UI-385.3)
        val powerHolder = ZoneCalculatorStateHolder(
            zoneType = ZoneType.PWR_BIKE,
            initialCustomized = false,
            initialFtp = 270
        )
        assertEquals(6, powerHolder.state.calculatedZones?.size)
        assertEquals(true, powerHolder.state.canApply)

        powerHolder.onFtpChanged("300")
        assertEquals(listOf(165, 225, 270, 315, 360, 450), powerHolder.state.calculatedZones)

        // Verify HR calculator state holder & overwrite warning flow (REQ-UI-385.3)
        val hrHolder = ZoneCalculatorStateHolder(
            zoneType = ZoneType.HR_RUN,
            initialCustomized = true,
            initialHrMax = 190,
            initialHrRest = 50,
            initialHrMethod = HrMethod.KARVONEN
        )
        assertEquals(4, hrHolder.state.calculatedZones?.size)
        assertEquals(true, hrHolder.state.canApply)
        var savedImmediate = false
        hrHolder.onApplyClicked { savedImmediate = true }
        assertEquals(false, savedImmediate)
        assertEquals(true, hrHolder.state.showOverwriteWarning)
        hrHolder.onDismissOverwriteWarning()
        assertEquals(false, hrHolder.state.showOverwriteWarning)
    }

    @Test
    @Tst("TST-UI-348", "TST-GEO-004.4")
    fun testHeaderCalculateIconHiddenOnHrvDfaA1Tab() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneSettingsScreen(initialTab = 3)
            }
        }
        composeTestRule.waitForIdle()

        val calcDesc = context.getString(R.string.zone_calc_button)
        assertEquals(
            "Calculate icon must be hidden on the 4th HRV DFA a1 tab",
            0,
            composeTestRule.onAllNodesWithContentDescription(calcDesc).fetchSemanticsNodes().size
        )
    }
}
