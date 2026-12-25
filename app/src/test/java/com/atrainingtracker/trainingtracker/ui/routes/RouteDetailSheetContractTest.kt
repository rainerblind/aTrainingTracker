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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for [RouteDetailSheet] verifying rendered route details
 * and switch visibility when [onToggleSelection] is omitted vs supplied (REQ-UI-316, TST-UI-276, ATT-2861, ATT-10277).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteDetailSheetContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun sampleRoute(): RouteWithPath {
        val summary = RouteSummary(
            id = 123L,
            externalId = "ext-1",
            name = "Tegernsee Panorama",
            description = "Scenic lake loop",
            isSelected = false,
            distance = 42000.0,
            elevationGain = 620.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(0.0, LatLng(47.70, 11.75), 730.0),
            PathPoint(42000.0, LatLng(47.72, 11.77), 730.0)
        )
        return RouteWithPath(summary = summary, path = path)
    }

    @Tst("TST-UI-276", "TST-UI-2815")
    @Test
    fun testRouteDetailSheet_hidesSwitchWhenOnToggleSelectionIsNull() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    RouteDetailSheet(
                        routeWithPath = sampleRoute(),
                        isActiveNavigation = false,
                        onToggleSelection = null,
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Tegernsee Panorama").assertIsDisplayed()
        composeTestRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertDoesNotExist()
    }

    @Test
    fun testRouteDetailSheet_showsWorkingSwitchWhenOnToggleSelectionProvided() {
        var toggledState: Boolean? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    RouteDetailSheet(
                        routeWithPath = sampleRoute(),
                        isActiveNavigation = true,
                        onToggleSelection = { toggledState = it },
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Tegernsee Panorama").assertIsDisplayed()
        composeTestRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(true, toggledState)
    }
}
