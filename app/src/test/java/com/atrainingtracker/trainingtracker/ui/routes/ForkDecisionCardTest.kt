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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.routes.ForkBranchOption
import com.atrainingtracker.trainingtracker.routes.ForkDecisionState
import com.atrainingtracker.trainingtracker.routes.ForkDirection
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Behavioral Compose UI and 9-locale localization tests for [ForkDecisionCard]
 * (REQ-MAP-031, REQ-UI-330 / TST-UI-290 / TST-UI-297).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ForkDecisionCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private val forkAlertKeys = listOf(
        "fork_alert_title",
        "fork_approaching_in_m",
        "fork_dismiss",
        "fork_direction_left",
        "fork_direction_straight",
        "fork_direction_right"
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-290", "TST-UI-297", "TST-UI-2815")
    @Test
    fun forkDirection_hasValidStringResources() {
        assertEquals(R.string.fork_direction_left, ForkDirection.LEFT.labelRes)
        assertEquals(R.string.fork_direction_straight, ForkDirection.STRAIGHT.labelRes)
        assertEquals(R.string.fork_direction_right, ForkDirection.RIGHT.labelRes)
    }

    @Test
    fun forkDecisionCard_rendersGroupedBranchesAndDispatchesSelectionAndDismiss() {
        val state = ForkDecisionState(
            divergenceCoordinate = LatLng(48.5100, 9.0000),
            distanceToForkMeters = 245.0,
            branches = listOf(
                ForkBranchOption(101L, "Waldenbuch Scenic Loop", 38400.0, 420.0, ForkDirection.LEFT, -35.0),
                ForkBranchOption(102L, "Dettenhausen Fast Ridge", 54200.0, 680.0, ForkDirection.RIGHT, 40.0)
            ),
            isApproaching = true
        )
        var selectedRouteId: Long? = null
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ForkDecisionCard(
                    decisionState = state,
                    overlayAlpha = 0.85f,
                    onRouteSelected = { selectedRouteId = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.fork_alert_title), substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.fork_direction_left)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.fork_direction_right)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Waldenbuch Scenic Loop").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(101L, selectedRouteId)

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.fork_dismiss)).performClick()
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun forkAlertStrings_existAcrossAll9Languages() {
        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in forkAlertKeys) {
                val value = strings[key]
                assertNotNull("Key '$key' must exist in locale $locale", value)
                assertFalse("Value for '$key' in locale $locale must not be blank", value!!.isBlank())
            }
        }
    }
}
