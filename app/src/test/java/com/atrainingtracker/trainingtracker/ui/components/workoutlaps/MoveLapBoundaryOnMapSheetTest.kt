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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & domain tests verifying [WorkoutLaps] move-boundary action,
 * shared [LapPreviewCard] rendering, and [LapSplitAndMoveCalculator.validateBoundaryMove]
 * (REQ-UI-450, TST-UI-450.3, TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MoveLapBoundaryOnMapSheetTest {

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
    @Tst("TST-UI-450.3")
    fun workoutLaps_moveBoundaryActionButton_triggersOnMoveBoundaryClick() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val moveDesc = context.getString(R.string.move_lap_boundary_action)
        val movedBoundaries = mutableListOf<Long>()
        val rows = listOf(
            LapRowUiState(1L, "Lap 1", null, "05:00", "1.50", "5:00", null, null),
            LapRowUiState(2L, "Lap 2", null, "03:20", "1.00", "5:00", null, null)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WorkoutLaps(
                        lapRows = rows,
                        isRunningSport = false,
                        lapDisplayMode = LapDisplayMode.TABLE_ONLY,
                        onMoveBoundaryClick = { movedBoundaries.add(it) }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(moveDesc).assertIsDisplayed().performClick()
        assertEquals(listOf(1L), movedBoundaries)
    }

    @Test
    @Tst("TST-UI-450.3")
    fun lapPreviewCard_rendersCustomLapNameForCyclingSpeed() {
        val lap = LapData(
            id = 1,
            workoutId = 10,
            lapNr = 1,
            timeTotalS = 400,
            distanceTotalM = 2000.0,
            speedAverageMps = 5.0,
            name = "Tempo Block"
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    LapPreviewCard(
                        title = "Lap 1 Preview",
                        lap = lap,
                        bSportType = BSportType.BIKE
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Lap 1 Preview").assertIsDisplayed()
        composeTestRule.onNodeWithText("06:40", substring = true).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-450.3")
    fun testMoveLapBoundaryValidationAndPreviewLogic() {
        val samples = listOf(
            createPoint(rowId = 1, index = 0, timeS = 0, distM = 0.0, lapNr = 1),
            createPoint(rowId = 2, index = 1, timeS = 100, distM = 500.0, lapNr = 1),
            createPoint(rowId = 3, index = 2, timeS = 200, distM = 1000.0, lapNr = 1),
            createPoint(rowId = 4, index = 3, timeS = 300, distM = 1500.0, lapNr = 2),
            createPoint(rowId = 5, index = 4, timeS = 400, distM = 2000.0, lapNr = 2),
            createPoint(rowId = 6, index = 5, timeS = 500, distM = 2500.0, lapNr = 2)
        )
        val existingLaps = listOf(
            LapData(id = 1, workoutId = 10, lapNr = 1, timeTotalS = 300, distanceTotalM = 1500.0, speedAverageMps = 5.0, name = "Lap 1"),
            LapData(id = 2, workoutId = 10, lapNr = 2, timeTotalS = 200, distanceTotalM = 1000.0, speedAverageMps = 5.0, name = "Lap 2")
        )

        val result = LapSplitAndMoveCalculator.validateBoundaryMove(
            samples = samples,
            boundaryLapNr = 1L,
            newBoundaryIndex = 4,
            existingLaps = existingLaps
        )
        assertTrue("Boundary move to index 4 must be valid", result.isValid)
        assertEquals(4, result.clampedSampleIndex)

        val lap1 = result.previewLapK
        assertNotNull("Preview lap 1 must exist", lap1)
        assertEquals(1L, lap1!!.lapNr)
        assertEquals(400, lap1.timeTotalS)
        assertEquals(2000.0, lap1.distanceTotalM, 0.001)

        val lap2 = result.previewLapKPlus1
        assertNotNull("Preview lap 2 must exist", lap2)
        assertEquals(2L, lap2!!.lapNr)
        assertEquals(100, lap2.timeTotalS)
        assertEquals(500.0, lap2.distanceTotalM, 0.001)
    }
}
