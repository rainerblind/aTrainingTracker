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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.zones.HrvZoneComparisonMath
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI & math regression test verifying [HrvThresholdSummaryCard] and
 * [HrvZoneComparisonMath] safely handle `NaN` / `Infinity` inputs without throwing
 * `IllegalArgumentException` (`REQ-STB-039.4`, `TST-STB-039.4`, `REQ-PRO-132`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HrvThresholdSummaryCardNonFiniteUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-STB-039.4")
    fun testHrvZoneComparisonMathAndSummaryCard_tolerateNonFiniteInputsWithoutCrash() {
        val comparison = HrvZoneComparisonMath.computeComparison(
            hrvt1Watts = Double.NaN,
            hrvt2Watts = Double.POSITIVE_INFINITY,
            configuredFtp = 250,
            hrvt1Bpm = Double.NaN,
            hrvt2Bpm = Double.NEGATIVE_INFINITY,
            configuredHrMax = 190
        )
        assertNull(comparison.powerT1Delta)
        assertNull(comparison.powerT2Delta)
        assertNull(comparison.hrT1Delta)
        assertNull(comparison.hrT2Delta)

        val pos = com.google.android.gms.maps.model.LatLng(48.1, 11.5)
        val poisonedPoints = listOf(
            PathPoint(distance = 0.0, latLng = pos, altitude = 0.0, timeSec = 600L, hr = 130, power = 180, speedMps = Double.POSITIVE_INFINITY, hrvDfaA1 = Double.NaN, hrvArtifactRate = Double.NaN),
            PathPoint(distance = 50.0, latLng = pos, altitude = 0.0, timeSec = 660L, hr = 145, power = 210, speedMps = Double.NaN, hrvDfaA1 = 0.90, hrvArtifactRate = 1.0),
            PathPoint(distance = 100.0, latLng = pos, altitude = 0.0, timeSec = 720L, hr = 165, power = 260, speedMps = 3.0, hrvDfaA1 = Double.POSITIVE_INFINITY, hrvArtifactRate = Double.POSITIVE_INFINITY)
        )

        composeTestRule.setContent {
            MaterialTheme {
                HrvThresholdSummaryCard(
                    points = poisonedPoints,
                    configuredFtp = 250,
                    configuredHrMax = 190,
                    onUpdateFtp = {},
                    onCalibrateMader = { _, _ -> }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hrv_threshold_summary_card").assertIsDisplayed()
    }
}
