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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.LocationCalibrationStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI test verifying [LocationCalibrationBadge] renders calibrated
 * finite altitudes cleanly and falls back safely to the calibrated `"--"` placeholder (`ATT-10151`
 * parity) on `NaN`/`±Infinity` reference altitudes without throwing (`REQ-STB-041.3`, `TST-STB-041.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocationCalibrationBadgeUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-STB-041.3")
    fun locationCalibrationBadge_rendersFiniteCalibratedAndFallsBackOnNonFiniteAltitude() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column {
                    LocationCalibrationBadge(
                        status = LocationCalibrationStatus(
                            locationId = 1L,
                            locationName = "Home",
                            referenceAltitude = 520.0,
                            isCalibrated = true,
                            source = ElevationSource.MANUAL_USER
                        )
                    )
                    LocationCalibrationBadge(
                        status = LocationCalibrationStatus(
                            locationId = 2L,
                            locationName = "NaNPeak",
                            referenceAltitude = Double.NaN,
                            isCalibrated = true,
                            source = ElevationSource.MANUAL_USER
                        )
                    )
                    LocationCalibrationBadge(
                        status = LocationCalibrationStatus(
                            locationId = 3L,
                            locationName = "InfPass",
                            referenceAltitude = Double.POSITIVE_INFINITY,
                            isCalibrated = true,
                            source = ElevationSource.MANUAL_USER
                        )
                    )
                    LocationCalibrationBadge(
                        status = LocationCalibrationStatus(
                            locationId = 4L,
                            locationName = "NegInfValley",
                            referenceAltitude = Double.NEGATIVE_INFINITY,
                            isCalibrated = true,
                            source = ElevationSource.MANUAL_USER
                        )
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Home", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.location_calibrated_format, "NaNPeak", "--")
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.location_calibrated_format, "InfPass", "--")
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.location_calibrated_format, "NegInfValley", "--")
        ).assertIsDisplayed()
    }
}
