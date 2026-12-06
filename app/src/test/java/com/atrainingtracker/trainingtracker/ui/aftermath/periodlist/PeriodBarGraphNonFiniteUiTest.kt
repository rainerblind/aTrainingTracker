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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import android.app.Application
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI test verifying [PeriodBarGraph] renders safely when periods
 * contain `NaN` / `Infinity` distances without crashing Compose `Modifier.fillMaxHeight` or
 * `Modifier.weight` (`REQ-STB-039.5`, `TST-STB-039.5`, `REQ-PRO-132`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PeriodBarGraphNonFiniteUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
    }

    @Test
    @Tst("TST-STB-039.5")
    fun testPeriodBarGraph_rendersWithoutCrashWhenDistancesAreNaNOrInfinity() {
        val periods = listOf(
            PeriodSummary(
                periodLabel = "Today",
                periodDateRange = "",
                periodType = PeriodType.DAY,
                startTimestampS = 1792540800L,
                endTimestampS = 1792627200L,
                totalWorkouts = 2,
                totalDurationSec = 3600L,
                totalDistance = Double.NaN,
                sportStats = mapOf(
                    BSportType.BIKE to SportStats(1, 1800L, Double.POSITIVE_INFINITY, 100L, emptyMap(), null),
                    BSportType.RUN to SportStats(1, 1800L, Double.NaN, 50L, emptyMap(), null)
                ),
                sortKey = "2026-10-21"
            ),
            PeriodSummary(
                periodLabel = "Yesterday",
                periodDateRange = "",
                periodType = PeriodType.DAY,
                startTimestampS = 1792454400L,
                endTimestampS = 1792540800L,
                totalWorkouts = 1,
                totalDurationSec = 1800L,
                totalDistance = 10_000.0,
                sportStats = mapOf(
                    BSportType.BIKE to SportStats(1, 1000L, 6_000.0, 50L, emptyMap(), null),
                    BSportType.RUN to SportStats(1, 800L, 4_000.0, 30L, emptyMap(), null)
                ),
                sortKey = "2026-10-20"
            )
        )

        composeTestRule.setContent {
            MaterialTheme {
                PeriodBarGraph(
                    periods = periods,
                    currentScrollState = rememberLazyListState(),
                    onBarClick = {},
                    selectedMetric = PeriodBarMetric.DISTANCE
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("10km").assertExists()
    }
}
