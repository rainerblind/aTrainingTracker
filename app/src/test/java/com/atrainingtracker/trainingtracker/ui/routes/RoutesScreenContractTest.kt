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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.MapVisualization
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.toMapRoute
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI, polyline styling, and 9-locale tests for [EditRouteScreen] and
 * [toMapRoute] navigation styling (REQ-UI-347 / REQ-UI-423 / TST-UI-307 / TST-UI-387).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RoutesScreenContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private val samplePath = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0),
        PathPoint(distance = 100.0, latLng = LatLng(48.001, 11.001), altitude = 505.0)
    )

    private fun createRouteWithPath(id: Long, isSelected: Boolean): RouteWithPath {
        val summary = RouteSummary(
            id = id,
            externalId = "ext_$id",
            name = "Test Route $id",
            description = "Test description",
            isSelected = isSelected,
            distance = 5000.0,
            elevationGain = 200.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        return RouteWithPath(summary = summary, path = samplePath)
    }

    @Tst("TST-UI-307", "TST-UI-387", "TST-MAP-056.5", "TST-UI-2815")
    @Test
    fun testEditRouteScreen_rendersFieldsAndDispatchesSaveAndCancel() {
        val summary = createRouteWithPath(101L, isSelected = true).summary
        var saved: RouteSummary? = null
        var cancelled = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditRouteScreen(
                    routeSummary = summary,
                    onSave = { saved = it },
                    onCancel = { cancelled = true }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.route_edit)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Test Route 101").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.save))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(101L, saved?.id)

        composeTestRule.onNodeWithText(context.getString(R.string.cancel))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue(cancelled)
    }

    @Test
    fun testRoutePreview_passiveUnselectedSelectedAndActiveNavigationStyling() {
        val unselected = createRouteWithPath(101L, isSelected = false).toMapRoute(isActiveNavigation = false)
        assertFalse(unselected.isActiveNavigation)
        assertEquals(TTColor.RouteUnselected, unselected.color)
        assertEquals(6f, unselected.width, 0.001f)
        assertNotNull(unselected.pattern)

        val selected = createRouteWithPath(101L, isSelected = true).toMapRoute(isActiveNavigation = false)
        assertFalse(selected.isActiveNavigation)
        assertEquals(TTColor.RouteSelected, selected.color)
        assertEquals(10f, selected.width, 0.001f)
        assertNotNull(selected.pattern)

        val active = createRouteWithPath(101L, isSelected = true).toMapRoute(isActiveNavigation = true)
        assertTrue(active.isActiveNavigation)
        assertEquals(TTColor.RouteActiveNavigation, active.color)
        assertEquals(MapVisualization.ROUTE_ACTIVE_NAVIGATION_WIDTH, active.width, 0.001f)
        assertNull(active.pattern)
    }

    @Test
    fun testRouteEditingStrings_9LanguageParity() {
        val requiredKeys = listOf("route_edit", "name", "route_sport_type", "route_description", "save", "cancel")
        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in requiredKeys) {
                val value = strings[key]
                assertNotNull("Key '$key' must exist in locale $locale", value)
                assertTrue("Key '$key' must not be blank in locale $locale", value!!.isNotBlank())
            }
        }
    }
}
