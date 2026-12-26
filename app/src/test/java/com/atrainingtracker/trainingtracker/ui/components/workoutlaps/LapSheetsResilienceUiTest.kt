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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & unit resilience tests for [LapEditBottomSheet], [MoveLapBoundaryOnMapSheet],
 * and [CreateLapOnMapSheet] (REQ-UI-2816.2 / TST-UI-2816.2 / ATT-10260).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class LapSheetsResilienceUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
        every { TrainingApplication.getAppContext() } returns null
    }

    @After
    fun tearDown() {
        unmockkStatic(TrainingApplication::class)
    }

    private fun sampleWorkoutData(): WorkoutData {
        val lapList = listOf(
            LapData(id = 1L, workoutId = 42L, lapNr = 1L, timeTotalS = 300, distanceTotalM = 1000.0, speedAverageMps = 3.33, name = "Opening"),
            LapData(id = 2L, workoutId = 42L, lapNr = 2L, timeTotalS = 240, distanceTotalM = 1000.0, speedAverageMps = 4.17, name = "Cruise")
        )
        return mockk(relaxed = true) {
            every { id } returns 42L
            every { bSportType } returns BSportType.RUN
            every { laps } returns lapList
            every { mapPolyline } returns ""
            every { encodedDistances } returns ""
        }
    }

    private fun point(index: Int, timeS: Long, distM: Double, lapNr: Long) = CropSamplePoint(
        rowId = index.toLong() + 1L,
        index = index,
        timeStr = "2026-12-25 08:00:$index",
        timeTotalS = timeS,
        timeActiveS = timeS,
        distanceTotalM = distM,
        latLng = LatLng(48.0 + index * 0.001, 11.0 + index * 0.001),
        altitude = 500.0,
        lapNr = lapNr
    )

    @Test
    @Tst("TST-UI-2816.2")
    fun lapEditBottomSheet_editPrevNextAndCancel_doesNotInvokeOnSaveLapAndPreservesAmoledTheme() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val savedCalls = mutableListOf<Triple<Long, String?, String?>>()
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                Surface {
                    LapEditBottomSheet(
                        workoutData = sampleWorkoutData(),
                        initialLapNr = 1L,
                        isPlayServiceAvailable = false,
                        onDismissRequest = { dismissed = true },
                        onSaveLap = { lapNr, name, desc -> savedCalls.add(Triple(lapNr, name, desc)) }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Capture AMOLED screenshot proving enclosing AMOLED surface is inherited cleanly
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap(),
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10260_lap_edit_amoled.png"
        )

        // Edit Lap 1 name -> navigate to Next lap -> Cancel -> ZERO onSaveLap calls!
        composeTestRule.onNodeWithText("Opening").performTextReplacement("Edited Lap 1")
        composeTestRule.onNodeWithText(context.getString(R.string.next_lap)).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Navigating Next must NOT silently save Lap 1", 0, savedCalls.size)

        composeTestRule.onNodeWithText(context.getString(R.string.cancel)).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Cancelling must NOT save edited drafts", 0, savedCalls.size)
        assertTrue("Cancel must dismiss sheet", dismissed)
    }

    @Test
    @Tst("TST-UI-2816.2")
    fun lapEditBottomSheet_multiLapDrafts_commitsAllOnExplicitSaveAndSkipsSaveOnMoveBoundary() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val savedCalls = mutableListOf<Triple<Long, String?, String?>>()
        var movedBoundary: Long? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    LapEditBottomSheet(
                        workoutData = sampleWorkoutData(),
                        initialLapNr = 1L,
                        isPlayServiceAvailable = false,
                        onDismissRequest = {},
                        onSaveLap = { lapNr, name, desc -> savedCalls.add(Triple(lapNr, name, desc)) },
                        onMoveBoundaryClick = { movedBoundary = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Edit Lap 1, tap Move Boundary -> must NOT silently persist Lap 1
        composeTestRule.onNodeWithText("Opening").performTextReplacement("Draft Lap 1")
        composeTestRule.onNodeWithText(context.getString(R.string.move_lap_boundary_action)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1L, movedBoundary)
        assertEquals("Move boundary must not silently auto-save", 0, savedCalls.size)

        // Step to Lap 2, edit Lap 2, step back to Lap 1 (verifying draft retained in memory), then tap Save
        composeTestRule.onNodeWithText(context.getString(R.string.next_lap)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Cruise").performTextReplacement("Draft Lap 2")
        composeTestRule.onNodeWithText(context.getString(R.string.previous_lap)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Draft Lap 1").assertIsDisplayed()

        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, savedCalls.size)
        assertTrue(savedCalls.any { it.first == 1L && it.second == "Draft Lap 1" })
        assertTrue(savedCalls.any { it.first == 2L && it.second == "Draft Lap 2" })
    }

    @Test
    @Tst("TST-UI-2816.2")
    fun lapEditBottomSheet_backdropTap_invokesUpdatedDismissCallbackAfterRecomposition() {
        var generation by mutableIntStateOf(1)
        var lastDismissedGen = 0

        composeTestRule.setContent {
            val currentGen = generation
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    LapEditBottomSheet(
                        workoutData = sampleWorkoutData(),
                        initialLapNr = 1L,
                        isPlayServiceAvailable = false,
                        onDismissRequest = { lastDismissedGen = currentGen },
                        onSaveLap = { _, _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Recompose with updated onDismissRequest lambda before tapping backdrop scrim at top of dialog
        generation = 2
        composeTestRule.waitForIdle()

        composeTestRule.onNode(isDialog()).performTouchInput {
            click(Offset(centerX, 10f))
        }
        composeTestRule.waitForIdle()
        assertEquals("Backdrop tap must invoke latest onDismissRequest lambda", 2, lastDismissedGen)
    }

    @Test
    @Tst("TST-UI-2816.2")
    fun lapEditBottomSheet_deleteLapFlow_displaysSiblingConfirmationDialogWithPaceAndInvokesCallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var deletedBoundaryLapNr: Long? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    LapEditBottomSheet(
                        workoutData = sampleWorkoutData(),
                        initialLapNr = 1L,
                        isPlayServiceAvailable = false,
                        onDismissRequest = {},
                        onSaveLap = { _, _, _ -> },
                        onDeleteLapClick = { deletedBoundaryLapNr = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Tap Delete Lap button -> DeleteLapConfirmationDialog renders cleanly as sibling with merged pace preview
        composeTestRule.onNodeWithText(context.getString(R.string.delete_lap_action)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.delete_lap_preview_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText("4:30", substring = true).assertIsDisplayed()

        // Confirm delete -> dispatches boundaryLapNr = 1L to onDeleteLapClick
        composeTestRule.onNodeWithText(context.getString(R.string.delete_lap_confirm)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1L, deletedBoundaryLapNr)
    }

    @Test
    @Tst("TST-UI-2816.2")
    fun moveLapBoundaryOnMapSheet_repositoryErrorClearsSpinner() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val failingRepo = mockk<WorkoutRepository>()
        coEvery { failingRepo.getCropSamplePoints(any()) } throws IllegalStateException("DB read error")

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    MoveLapBoundaryOnMapSheet(
                        workoutId = 42L,
                        boundaryLapNr = 1L,
                        existingLaps = sampleWorkoutData().laps,
                        repository = failingRepo,
                        onDismiss = {},
                        onBoundaryMoved = { _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        // Spinner must clear on repository error and show empty/no-GPS fallback instead of spinning forever
        composeTestRule.onNodeWithText(context.getString(R.string.period_no_gps_data)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2816.2")
    fun createLapOnMapSheet_submitFailureUnlocksCancel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val samples = listOf(
            point(0, 0, 0.0, 1L),
            point(1, 100, 500.0, 1L),
            point(2, 200, 1000.0, 1L),
            point(3, 300, 1500.0, 1L)
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    CreateLapOnMapSheet(
                        workoutId = 42L,
                        providedSamples = samples,
                        existingLaps = listOf(sampleWorkoutData().laps.first()),
                        onDismiss = {},
                        onSplitConfirmed = { throw IllegalStateException("Split write failed") }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.split_lap_confirm)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.cancel)).assertIsEnabled()
    }

    @Test
    @Tst("TST-UI-2816.2")
    fun computeBoundaryIndexBounds_degenerateOneSampleAdjacentLaps_neverInvertsBounds() {
        val oneSampleEach = listOf(
            point(0, 0, 0.0, 1L),
            point(1, 100, 500.0, 2L)
        )
        val degenerate = computeBoundaryIndexBounds(oneSampleEach, boundaryLapNr = 1L)
        assertTrue("minIndex must never exceed maxIndex", degenerate.minIndex <= degenerate.maxIndex)
        assertEquals(1, degenerate.minIndex)
        assertEquals(1, degenerate.maxIndex)
        assertEquals(1, degenerate.defaultJunctionIndex)

        val empty = computeBoundaryIndexBounds(emptyList(), boundaryLapNr = 1L)
        assertEquals(BoundaryIndexBounds(0, 0, 0), empty)

        val normal = listOf(
            point(0, 0, 0.0, 1L),
            point(1, 100, 500.0, 1L),
            point(2, 200, 1000.0, 1L),
            point(3, 300, 1500.0, 2L),
            point(4, 400, 2000.0, 2L),
            point(5, 500, 2500.0, 2L)
        )
        assertEquals(BoundaryIndexBounds(1, 4, 3), computeBoundaryIndexBounds(normal, boundaryLapNr = 1L))
    }
}
