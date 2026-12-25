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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Behavioral Compose UI and structural excision tests verifying clean flat [RouteTabbedScreen]
 * presentation without corridor grouping or gateway filter chips (TST-MAP-037 / REQ-MAP-035).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteTabbedCleanLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-MAP-037", "TST-TST-002", "TST-UI-2815")
    @Test
    fun routeTabbedScreen_rendersCleanFlatRouteListWithoutCorridorGrouping() {
        val route = RouteWithPath(
            summary = RouteSummary(
                id = 1L,
                externalId = "flat-1",
                name = "Clean Flat Route",
                description = "",
                isSelected = false,
                distance = 25000.0,
                elevationGain = 210.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = listOf(
                PathPoint(0.0, LatLng(48.10, 11.55), 500.0),
                PathPoint(25000.0, LatLng(48.12, 11.58), 520.0)
            )
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    RouteTabbedScreen(
                        routesWithPath = listOf(route),
                        pagerState = rememberPagerState { 4 },
                        allSportsListState = rememberLazyListState(),
                        bikeListState = rememberLazyListState(),
                        runListState = rememberLazyListState(),
                        otherListState = rememberLazyListState(),
                        onMapClick = {},
                        onHeaderClick = {},
                        onToggleSelection = { _, _ -> },
                        onDeleteConfirmed = {},
                        onImportClick = {},
                        onSyncStravaClick = {},
                        isSyncing = false,
                        sortOrder = RouteSortOrder.NAME,
                        onSortOrderChange = {},
                        scrollToTop = false,
                        isLocationAvailable = false,
                        filterCriteria = RouteFilterCriteria()
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Clean Flat Route").assertIsDisplayed()
    }

    @Test
    fun obsoleteCorridorFilesAndConfigFields_areDeleted() {
        val corridorClassifier = File("src/main/java/com/atrainingtracker/trainingtracker/routes/RouteCorridorClassifier.kt")
        val boundingBoxCalc = File("src/main/java/com/atrainingtracker/trainingtracker/routes/RouteBoundingBoxCalculator.kt")
        val gatewayChipsRow = File("src/main/java/com/atrainingtracker/trainingtracker/ui/routes/GatewayFilterChipsRow.kt")

        assertFalse("RouteCorridorClassifier.kt must be deleted", corridorClassifier.exists())
        assertFalse("RouteBoundingBoxCalculator.kt must be deleted", boundingBoxCalc.exists())
        assertFalse("GatewayFilterChipsRow.kt must be deleted", gatewayChipsRow.exists())

        val fields = TuningConfig::class.java.declaredFields.map { it.name }
        assertFalse("TuningConfig must not contain corridorGroupingEnabled", fields.contains("corridorGroupingEnabled"))
        assertFalse("TuningConfig must not contain focusedThumbnailZoomEnabled", fields.contains("focusedThumbnailZoomEnabled"))
    }
}
