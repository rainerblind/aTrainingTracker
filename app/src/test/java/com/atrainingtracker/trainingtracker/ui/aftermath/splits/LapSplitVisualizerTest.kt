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

package com.atrainingtracker.trainingtracker.ui.aftermath.splits

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit and behavioral Compose UI tests verifying [LapSplitVisualizerCard] data model compliance,
 * fastest-split rabbit badge rendering (zero hedgehog icon), expansion, and lap selection
 * (`REQ-UI-204`, `TST-UI-158`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class LapSplitVisualizerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun createLap(
        lapNr: Long,
        speedMps: Double,
        distanceM: Double = 1000.0,
        timeS: Int = 300
    ): LapData {
        return LapData(
            id = lapNr,
            workoutId = 1L,
            lapNr = lapNr,
            timeStart = "2026-10-01 10:00:00",
            timeTotalS = timeS,
            distanceTotalM = distanceM,
            speedAverageMps = speedMps,
            name = null,
            description = null
        )
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testLapSplitVisualizerCard_rendersRabbitBadgeExpandsAllLapsAndDispatchesLapClick() {
        val laps = listOf(
            createLap(1L, speedMps = 3.5),
            createLap(2L, speedMps = 4.2),
            createLap(3L, speedMps = 3.8),
            createLap(4L, speedMps = 3.6)
        )
        val data = LapSplitCalculator.calculateSplitData(laps, BSportType.RUN)!!
        val clickedLaps = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                LapSplitVisualizerCard(
                    splitData = data,
                    selectedLapNr = 2L,
                    onLapClick = { clickedLaps.add(it) }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.aftermath_laps_splits_title)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.cd_fastest_split)).assertIsDisplayed()
        composeTestRule.onNodeWithText("🐇", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("🦔", substring = true).assertDoesNotExist()

        // Initially collapsed to 3 laps; lap 4 hidden until "Show all" clicked
        composeTestRule.onNodeWithText("Lap 4").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.show_all_laps, 4)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Lap 4").assertIsDisplayed()

        // Clicking a split invokes onLapClick with its lapNr
        composeTestRule.onNodeWithText("Lap 4").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(4L), clickedLaps)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testVisualizerDataModel_identifiesBestSplitForBadge() {
        val laps = listOf(
            createLap(1L, speedMps = 3.5),
            createLap(2L, speedMps = 4.2),
            createLap(3L, speedMps = 3.8)
        )

        val data = LapSplitCalculator.calculateSplitData(laps, BSportType.RUN)
        assertNotNull(data)
        assertEquals(3, data!!.splits.size)

        val bestSplit = data.splits.find { it.isFastest }
        assertNotNull("Fastest split must be tagged for 'Best' badge", bestSplit)
        assertEquals(2L, bestSplit!!.lapNr)
        assertEquals(2L, data.fastestLapNr)

        assertFalse(data.splits[0].isFastest)
        assertFalse(data.splits[2].isFastest)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testVisualizerDataModel_columnarPropertiesPresent() {
        val laps = listOf(
            createLap(1L, speedMps = 3.0, distanceM = 1000.0, timeS = 333),
            createLap(2L, speedMps = 4.0, distanceM = 1000.0, timeS = 250)
        )

        val data = LapSplitCalculator.calculateSplitData(laps, BSportType.RUN)
        assertNotNull(data)

        data!!.splits.forEach { split ->
            assertTrue("Lap number must be positive", split.lapNr > 0)
            assertTrue("Distance must be > 0", split.distanceMeters > 0.0)
            assertTrue("Duration must be > 0", split.durationSec > 0)
            assertTrue("Formatted pace or speed must not be blank", split.formattedPaceOrSpeed.isNotBlank())
            assertTrue("Relative ratio must be between 0.25 and 1.0", split.relativeRatio in 0.25f..1.0f)
        }
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testVisualizerDataModel_customLapNamesPreserved() {
        val laps = listOf(
            LapData(
                id = 1L, workoutId = 1L, lapNr = 1L, timeStart = "2026-10-01 10:00:00",
                timeTotalS = 300, distanceTotalM = 1000.0, speedAverageMps = 3.33, name = "Warm-up", description = null
            ),
            LapData(
                id = 2L, workoutId = 1L, lapNr = 2L, timeStart = "2026-10-01 10:05:00",
                timeTotalS = 240, distanceTotalM = 1000.0, speedAverageMps = 4.16, name = "Intervall 1", description = null
            ),
            LapData(
                id = 3L, workoutId = 1L, lapNr = 3L, timeStart = "2026-10-01 10:09:00",
                timeTotalS = 360, distanceTotalM = 1000.0, speedAverageMps = 2.77, name = null, description = null
            )
        )

        val data = LapSplitCalculator.calculateSplitData(laps, BSportType.RUN)
        assertNotNull(data)
        assertEquals(3, data!!.splits.size)

        assertEquals("Warm-up", data.splits[0].displayName)
        assertEquals("Intervall 1", data.splits[1].displayName)
        assertEquals("Lap 3", data.splits[2].displayName)
    }
}
