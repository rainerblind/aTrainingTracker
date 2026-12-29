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

package com.atrainingtracker.trainingtracker.ui.components.strava

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaActivity
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaBestEffort
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaSegmentEffort
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & performance tests verifying that high-density Strava activities
 * render and format smoothly using a shared [TimeFormatter] (REQ-UI-254 / ATT-2178 / TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class StravaActivitySectionPerformanceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-2828.3")
    fun stravaActivitySection_rendersSegmentAndBestEffortRowsWithSharedTimeFormatter() {
        val sharedFormatter = TimeFormatter()
        val segments = listOf(
            StravaSegmentEffort(
                name = "Olympiaberg Climb",
                elapsedTimeSec = 185,
                prRank = 1,
                komRank = 3,
                isStarred = true,
                segmentId = 1001L
            )
        )
        val bestEfforts = listOf(
            StravaBestEffort(
                name = "5k",
                elapsedTimeSec = 1230,
                prRank = 2,
                distanceMeters = 5000.0
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    androidx.compose.foundation.layout.Column {
                        SegmentPrCelebrationBanner(
                            efforts = segments,
                            timeFormatter = sharedFormatter
                        )
                        BestEffortRow(
                            effort = bestEfforts.first(),
                            timeFormatter = sharedFormatter
                        )
                        SegmentEffortRow(
                            effort = segments.first(),
                            isStarred = false,
                            timeFormatter = sharedFormatter
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        composeTestRule.onNodeWithText("5k").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(com.atrainingtracker.R.string.strava_pr_rank_format, 2))
            .assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2828.3")
    fun testHighDensityActivity_50SegmentEfforts_formatsSmoothlyWithSharedFormatter() {
        val timeFormatter = TimeFormatter()
        val segments = (1..50).map { i ->
            StravaSegmentEffort(
                name = "Segment $i",
                elapsedTimeSec = 100 + i * 15,
                prRank = if (i % 5 == 0) 1 else null,
                komRank = if (i == 1) 1 else null,
                isStarred = i % 3 == 0,
                segmentId = 1000L + i
            )
        }
        val bestEfforts = (1..20).map { i ->
            StravaBestEffort(
                name = "Best Effort $i",
                elapsedTimeSec = 300 + i * 30,
                prRank = if (i == 1) 1 else null,
                distanceMeters = (i * 1000).toDouble()
            )
        }

        val activity = StravaActivity(id = 999_999L, segmentEfforts = segments, bestEfforts = bestEfforts)
        assertEquals(50, activity.segmentEfforts.size)
        assertEquals(20, activity.bestEfforts.size)

        val formattedTimes = mutableListOf<String>()
        val startNs = System.nanoTime()
        for (effort in activity.segmentEfforts) {
            formattedTimes.add(timeFormatter.format(effort.elapsedTimeSec.toLong()))
        }
        for (effort in activity.bestEfforts) {
            formattedTimes.add(timeFormatter.format(effort.elapsedTimeSec.toLong()))
        }
        val durationMs = (System.nanoTime() - startNs) / 1_000_000

        assertEquals(70, formattedTimes.size)
        assertTrue("70 items formatted in under 250ms with shared formatter (actual=${durationMs}ms)", durationMs < 250)
    }
}
