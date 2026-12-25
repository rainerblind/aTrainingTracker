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

package com.atrainingtracker.trainingtracker.ui.routes

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests for [RouteSelectorContent] mid-ride "Take Me Home" entry point
 * (REQ-UI-282 / TST-UI-242.1 / ATT-2462).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteSelectorMidRideContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun mockSelectorVm(): RouteSelectorViewModel = mockk(relaxed = true) {
        every { uiState } returns MutableStateFlow(RouteSelectorUiState())
    }

    @Tst("TST-UI-242.1", "TST-UI-2815")
    @Test
    fun routeSelectorContent_showsMidRideHeimwegCardOnlyWhenMidRideIsTrue() {
        var homeTriggered = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteSelectorContent(
                    viewModel = mockSelectorVm(),
                    onRouteSelected = {},
                    isMidRide = true,
                    onTakeMeHome = { homeTriggered = true }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.take_me_home_title))
            .assertIsDisplayed()
            .performClick()
        assertTrue("Mid-ride Take Me Home card must invoke onTakeMeHome", homeTriggered)
    }

    @Test
    fun routeSelectorContent_hidesMidRideHeimwegCardWhenNotMidRide() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteSelectorContent(
                    viewModel = mockSelectorVm(),
                    onRouteSelected = {},
                    isMidRide = false,
                    onTakeMeHome = {}
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.take_me_home_title)).assertDoesNotExist()
    }
}
