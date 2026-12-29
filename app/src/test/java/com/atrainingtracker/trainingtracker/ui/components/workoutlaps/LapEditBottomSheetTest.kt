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
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for [LapEditBottomSheet] and [LapEditFormControls] verifying
 * lap navigation, draft stashing across laps, quick-tag chips, save/cancel callbacks,
 * and move-boundary / delete-lap actions (`TST-UI-2828.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1280dp-xxhdpi")
class LapEditBottomSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleLaps(): List<LapData> = listOf(
        LapData(
            id = 1L,
            workoutId = 42L,
            lapNr = 1L,
            timeTotalS = 300,
            distanceTotalM = 1000.0,
            speedAverageMps = 3.33,
            name = "Warmup",
            description = "Easy jog"
        ),
        LapData(
            id = 2L,
            workoutId = 42L,
            lapNr = 2L,
            timeTotalS = 240,
            distanceTotalM = 1000.0,
            speedAverageMps = 4.16,
            name = "Interval 1",
            description = null
        )
    )

    @Test
    @Tst("TST-UI-2828.3")
    fun lapEditFormControls_rendersMetricsQuickTagsAndDispatchesActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val laps = sampleLaps()
        var lastName = laps[0].name.orEmpty()
        var saveClicks = 0
        var cancelClicks = 0
        var nextClicks = 0
        var moveClicks = 0
        var deleteClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    LapEditFormControls(
                        currentLap = laps[0],
                        currentIndex = 0,
                        totalLaps = laps.size,
                        isRunningSport = true,
                        nameText = lastName,
                        descriptionText = laps[0].description.orEmpty(),
                        onNameChange = { lastName = it },
                        onDescriptionChange = {},
                        onCancel = { cancelClicks++ },
                        onSave = { saveClicks++ },
                        onPreviousLap = {},
                        onNextLap = { nextClicks++ },
                        onMoveBoundaryClick = { moveClicks++ },
                        onDeleteLapRequest = { deleteClicks++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Warmup").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.quick_tag_interval)).assertIsDisplayed().performClick()
        assertEquals(context.getString(R.string.quick_tag_interval), lastName)

        composeTestRule.onNodeWithText(context.getString(R.string.next_lap)).performClick()
        assertEquals(1, nextClicks)

        composeTestRule.onNodeWithText(context.getString(R.string.move_lap_boundary_action)).performClick()
        assertEquals(1, moveClicks)

        composeTestRule.onNodeWithText(context.getString(R.string.delete_lap_action)).performClick()
        assertEquals(1, deleteClicks)

        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        assertEquals(1, saveClicks)

        composeTestRule.onNodeWithText(context.getString(R.string.cancel)).performClick()
        assertEquals(1, cancelClicks)
    }

    @Test
    @Tst("TST-UI-2828.3")
    fun lapEditBottomSheet_stashesDraftsAcrossLapSwitchAndSavesModifiedLaps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val laps = sampleLaps()
        val workoutData = mockk<WorkoutData>(relaxed = true) {
            every { this@mockk.laps } returns laps
            every { bSportType } returns BSportType.RUN
            every { mapPolyline } returns ""
            every { id } returns 42L
        }
        val savedLaps = mutableListOf<Triple<Long, String?, String?>>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                LapEditBottomSheet(
                    workoutData = workoutData,
                    initialLapNr = 1L,
                    isPlayServiceAvailable = false,
                    onDismissRequest = {},
                    onSaveLap = { lapNr, name, desc -> savedLaps.add(Triple(lapNr, name, desc)) }
                )
            }
        }
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()

        // Tap quick-tag chip on Lap 1 -> modifies Lap 1 draft
        val intervalTag = context.getString(R.string.quick_tag_interval)
        composeTestRule.onNodeWithText(intervalTag).performClick()

        // Switch to Lap 2 -> Lap 1 draft must be stashed
        composeTestRule.onNodeWithText(context.getString(R.string.next_lap)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Interval 1").assertExists()

        // Modify Lap 2 name via quick-tag chip and click Save
        val recoveryTag = context.getString(R.string.quick_tag_recovery)
        composeTestRule.onNodeWithText(recoveryTag).performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()

        assertTrue("Lap 1 stashed draft must be saved", savedLaps.any { it.first == 1L && it.second == intervalTag })
        assertTrue("Lap 2 modified draft must be saved", savedLaps.any { it.first == 2L && it.second == recoveryTag })
    }

    @Test
    @Tst("TST-UI-2828.1")
    fun decodeEncodedDistancesSafely_returnsEmptyListOnTruncatedPolylineWithoutThrowing() {
        // Continuation byte '_' (ASCII 95 -> 95-63 = 32 >= 0x20) with no terminator triggers
        // StringIndexOutOfBoundsException inside NumericalEncodingUtils.decodeDoubles.
        assertEquals(emptyList<Double>(), decodeEncodedDistancesSafely("_"))
        assertEquals(emptyList<Double>(), decodeEncodedDistancesSafely("~~~"))
    }

    @Test
    @Tst("TST-UI-2828.1")
    fun lapEditMapSection_handlesTruncatedEncodedDistancesWithoutCrash() {
        val laps = sampleLaps()
        val workoutData = mockk<WorkoutData>(relaxed = true) {
            every { this@mockk.laps } returns laps
            every { bSportType } returns BSportType.BIKE
            every { mapPolyline } returns "_p~iF~ps|U_ulLnnqC"
            every { encodedDistances } returns "___"
            every { id } returns 42L
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    LapEditMapSection(
                        workoutData = workoutData,
                        currentLap = laps[0],
                        isPlayServiceAvailable = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }
}
