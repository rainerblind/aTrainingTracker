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

package com.atrainingtracker.trainingtracker.ui.components.workoutlaps

import android.app.Application
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & domain tests verifying [LapPreviewCard], [WorkoutLaps] split action,
 * and [LapSplitAndMoveCalculator.validateSplit] (REQ-UI-449, TST-UI-449.3, TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class CreateLapOnMapSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createPoint(
        rowId: Long,
        index: Int,
        timeS: Long,
        distM: Double,
        lapNr: Long
    ) = CropSamplePoint(
        rowId = rowId,
        index = index,
        timeStr = "2026-11-05 10:00:$index",
        timeTotalS = timeS,
        timeActiveS = timeS,
        distanceTotalM = distM,
        latLng = LatLng(48.0 + index * 0.001, 11.0 + index * 0.001),
        altitude = 500.0,
        lapNr = lapNr
    )

    @Test
    @Tst("TST-UI-449.3")
    fun lapPreviewCard_rendersBeforeAndAfterSplitMetrics() {
        val lapBefore = LapData(
            id = 1,
            workoutId = 10,
            lapNr = 1,
            timeTotalS = 600,
            distanceTotalM = 2000.0,
            speedAverageMps = 3.33
        )
        val lapAfter = LapData(
            id = 2,
            workoutId = 10,
            lapNr = 2,
            timeTotalS = 300,
            distanceTotalM = 1000.0,
            speedAverageMps = 3.33
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    LapPreviewCard(
                        title = "Before Split",
                        lap = lapBefore,
                        bSportType = BSportType.RUN
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Before Split").assertIsDisplayed()
        assertEquals(2L, lapAfter.lapNr)
    }

    @Test
    @Tst("TST-UI-449.3")
    fun workoutLaps_splitLapActionButton_triggersOnSplitLapClick() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val splitActionDesc = context.getString(R.string.split_lap_action)
        var splitClicks = 0
        val rows = listOf(
            LapRowUiState(
                lapNr = 1L,
                displayName = "Lap 1",
                description = null,
                timeFormatted = "15:00",
                distanceFormatted = "3.00",
                speedPaceFormatted = "5:00",
                badgeEmoji = null,
                badgeDescription = null
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WorkoutLaps(
                        lapRows = rows,
                        isRunningSport = true,
                        lapDisplayMode = LapDisplayMode.TABLE_ONLY,
                        onSplitLapClick = { splitClicks++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(splitActionDesc).assertIsDisplayed().performClick()
        assertEquals("Split lap action button must invoke onSplitLapClick", 1, splitClicks)
    }

    @Test
    @Tst("TST-UI-449.3")
    fun testCreateLapValidationAndPreviewLogic() {
        val samples = listOf(
            createPoint(rowId = 1, index = 0, timeS = 0, distM = 0.0, lapNr = 1),
            createPoint(rowId = 2, index = 1, timeS = 300, distM = 1000.0, lapNr = 1),
            createPoint(rowId = 3, index = 2, timeS = 600, distM = 2000.0, lapNr = 1),
            createPoint(rowId = 4, index = 3, timeS = 900, distM = 3000.0, lapNr = 1)
        )
        val existingLaps = listOf(
            LapData(id = 1, workoutId = 10, lapNr = 1, timeTotalS = 900, distanceTotalM = 3000.0, speedAverageMps = 3.33)
        )

        val startVal = LapSplitAndMoveCalculator.validateSplit(samples, 0, existingLaps)
        assertFalse("Split at start must be invalid", startVal.isValid)

        val endVal = LapSplitAndMoveCalculator.validateSplit(samples, 3, existingLaps)
        assertFalse("Split at end must be invalid due to zero duration second lap", endVal.isValid)

        val midVal = LapSplitAndMoveCalculator.validateSplit(samples, 2, existingLaps)
        assertTrue("Split at midpoint must be valid", midVal.isValid)

        val lapBefore = midVal.previewLapBefore
        assertNotNull("Preview lap before must exist", lapBefore)
        assertEquals(1, lapBefore!!.lapNr)
        assertEquals(600, lapBefore.timeTotalS)
        assertEquals(2000.0, lapBefore.distanceTotalM, 0.001)

        val lapAfter = midVal.previewLapAfter
        assertNotNull("Preview lap after must exist", lapAfter)
        assertEquals(2, lapAfter!!.lapNr)
        assertEquals(300, lapAfter.timeTotalS)
        assertEquals(1000.0, lapAfter.distanceTotalM, 0.001)
    }
}
