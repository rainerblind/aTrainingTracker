/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.routes

import android.app.Application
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
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and unit tests verifying zero-altitude elevation profile suppression
 * in [RouteItem] (REQ-UI-494.3, TST-UI-494.3).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteItemZeroElevationContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-494.3", "TST-UI-2815")
    @Test
    fun testHasValidElevationData_handlesZeroNullAndAuthenticAltitudes() {
        assertFalse(hasValidElevationData(emptyList(), 0.0))

        val nullPoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 9.0), altitude = null, timeSec = 0L),
            PathPoint(distance = 1000.0, latLng = LatLng(48.1, 9.1), altitude = null, timeSec = 100L)
        )
        assertFalse(hasValidElevationData(nullPoints, 0.0))
        assertTrue(hasValidElevationData(nullPoints, 125.0))

        val zeroPoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 9.0), altitude = 0.0, timeSec = 0L),
            PathPoint(distance = 1000.0, latLng = LatLng(48.1, 9.1), altitude = 0.00001, timeSec = 100L)
        )
        assertFalse(hasValidElevationData(zeroPoints, 0.0))

        val validPoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 9.0), altitude = 350.0, timeSec = 0L),
            PathPoint(distance = 1000.0, latLng = LatLng(48.1, 9.1), altitude = 380.0, timeSec = 100L)
        )
        assertTrue(hasValidElevationData(validPoints, 0.0))
    }

    @Test
    fun testRouteItem_rendersCleanlyForZeroElevationFlatTrack() {
        val summary = RouteSummary(
            id = 55L,
            externalId = "bike2work",
            name = "Flat Commute",
            description = "",
            isSelected = false,
            distance = 8000.0,
            elevationGain = 0.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val flatPoints = listOf(
            PathPoint(0.0, LatLng(48.0, 11.0), 0.0),
            PathPoint(8000.0, LatLng(48.05, 11.05), 0.0)
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    RouteItem(
                        summary = summary,
                        pathPoints = flatPoints,
                        onMapClick = {},
                        onHeaderClick = {},
                        onToggleSelection = { _, _ -> },
                        onDeleteConfirmed = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Flat Commute").assertIsDisplayed()
    }
}
