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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI verification for [EquipmentTabsScreen] header title parity with
 * navigation drawer destination label (`REQ-UI-422.3`, `TST-UI-385.4`, `REQ-PRO-132`, `REQ-UI-2827.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EquipmentTabsScreenContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-385.4", "TST-UI-2827.4")
    fun equipmentTabsScreen_rendersLocalizedManagementHeaderTitle() {
        val vm = mockk<EquipmentViewModel>(relaxed = true) {
            every { bikes } returns MutableStateFlow(emptyList())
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

        composeTestRule.onNodeWithText(context.getString(R.string.equipment_management_title))
            .assertIsDisplayed()
    }
}
