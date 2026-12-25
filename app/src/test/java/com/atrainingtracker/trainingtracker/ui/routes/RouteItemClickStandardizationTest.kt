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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests for [RouteItem] inspection-first click, [RouteSummaryHeader] edit button,
 * and delete-only long-press context menu (REQ-UI-191 / REQ-UI-061 / TST-UI-145).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteItemClickStandardizationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private val sampleSummary = RouteSummary(
        id = 101L,
        externalId = "sample_route_101",
        name = "Isar River Gravel Loop",
        description = "Scenic riverside trail",
        isSelected = true,
        distance = 34500.0,
        elevationGain = 320.0,
        bSportType = BSportType.BIKE,
        source = RouteSource.LOCAL_GPX
    )

    @Tst("TST-UI-145", "TST-UI-2815")
    @Test
    fun testRouteItem_clickNavigatesToInspectionAndLongPressShowsDeleteContextMenu() {
        var inspectedId: Long? = null
        val path = listOf(
            PathPoint(0.0, LatLng(48.10, 11.55), 500.0),
            PathPoint(1000.0, LatLng(48.11, 11.56), 520.0)
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    RouteItem(
                        summary = sampleSummary,
                        pathPoints = path,
                        onMapClick = { inspectedId = it },
                        onHeaderClick = {},
                        onToggleSelection = { _, _ -> },
                        onDeleteConfirmed = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Isar River Gravel Loop").assertIsDisplayed().performClick()
        assertEquals(101L, inspectedId)

        composeTestRule.onNodeWithText("Isar River Gravel Loop").performTouchInput { longClick() }
        composeTestRule.onNodeWithText(context.getString(R.string.delete)).assertIsDisplayed()
    }

    @Test
    fun testRouteSummaryHeader_editButtonDispatchesOnEditClick() {
        var editClicked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteSummaryHeader(
                    summary = sampleSummary,
                    onToggleSelection = {},
                    onEditClick = { editClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.route_edit))
            .assertIsDisplayed()
            .performClick()
        assertTrue(editClicked)
    }

    @Test
    fun testLocalizationParityRouteEditAcross9Locales() {
        for (locale in LocalizationTestCache.LOCALES) {
            val value = LocalizationTestCache.getStrings(locale)["route_edit"]
            assertNotNull("route_edit must exist in locale $locale", value)
            assertTrue("route_edit in locale $locale must not be blank", value!!.isNotBlank())
        }
    }
}
