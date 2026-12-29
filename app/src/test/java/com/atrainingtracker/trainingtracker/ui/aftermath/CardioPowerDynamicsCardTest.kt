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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI test verifying [CardioPowerDynamicsCard] renders safe `"--"`
 * fallbacks and never crashes on `NaN` / `Infinity` fields (`REQ-STB-039.5`, `TST-STB-039.5`, `REQ-PRO-132`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CardioPowerDynamicsCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-STB-039.5")
    fun testCardioPowerDynamicsCard_nonFiniteFieldsRenderFallbackWithoutCrash() {
        val corrupted = CardioPowerDynamicsRecord(
            workoutId = 10L,
            tauStart = Double.NaN,
            hr0Start = 60.0,
            kStart = Double.POSITIVE_INFINITY,
            hr200Start = Double.POSITIVE_INFINITY,
            r2Start = Double.NaN,
            rmseStart = Double.NEGATIVE_INFINITY,
            tauEnd = Double.NaN,
            hr0End = 65.0,
            kEnd = Double.NaN,
            hr200End = Double.POSITIVE_INFINITY,
            deltaHr200 = Double.NaN,
            deltaTau = Double.NEGATIVE_INFINITY
        )

        composeTestRule.setContent {
            MaterialTheme {
                CardioPowerDynamicsCard(record = corrupted)
            }
        }

        composeTestRule.waitForIdle()
        // All 4 non-finite fresh-window slots degrade cleanly to "--" without throwing IllegalArgumentException
        composeTestRule.onAllNodesWithText("--").assertCountEquals(4)
    }

    @Test
    @Tst("TST-STB-039.5")
    fun testCardioPowerDynamicsCard_finiteEndWithNonFiniteDeltasRendersSafely() {
        val partial = CardioPowerDynamicsRecord(
            workoutId = 11L,
            tauStart = 32.0,
            hr0Start = 60.0,
            kStart = 0.4,
            hr200Start = 140.0,
            r2Start = 0.91,
            rmseStart = 2.1,
            tauEnd = 38.0,
            hr0End = 64.0,
            kEnd = 0.42,
            hr200End = 148.0,
            deltaHr200 = Double.NaN,
            deltaTau = Double.POSITIVE_INFINITY
        )

        composeTestRule.setContent {
            MaterialTheme {
                CardioPowerDynamicsCard(record = partial)
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("140 bpm").assertIsDisplayed()
        composeTestRule.onNodeWithText("148 bpm").assertIsDisplayed()
    }
}
