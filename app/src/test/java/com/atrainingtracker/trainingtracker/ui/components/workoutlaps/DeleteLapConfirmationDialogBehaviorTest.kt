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
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for [DeleteLapConfirmationDialog] verifying running reciprocal pace
 * formatting (`1.0 / speedAverageMps`), zero/NaN fallback (`"--"`), and cycling speed parity
 * (REQ-UI-2816.1 / TST-UI-2816.1 / ATT-10260).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class DeleteLapConfirmationDialogBehaviorTest {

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

    @Test
    @Tst("TST-UI-2816.1")
    fun deleteLapConfirmationDialog_runningSport_rendersReciprocalPaceFiveMinPerKm() {
        // 300s / 1000m combined -> 3.333333 m/s -> 1.0 / 3.333333 = 0.3 s/m -> 5:00 min/km
        val lap1 = LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 180, distanceTotalM = 600.0, speedAverageMps = 3.333333)
        val lap2 = LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 120, distanceTotalM = 400.0, speedAverageMps = 3.333333)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    DeleteLapConfirmationDialog(
                        currentLap = lap1,
                        allLaps = listOf(lap1, lap2),
                        isRunningSport = true,
                        onConfirm = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("5:00 min/km").assertIsDisplayed()

        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap(),
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10260_delete_lap_pace_light.png"
        )
    }

    @Test
    @Tst("TST-UI-2816.1")
    fun deleteLapConfirmationDialog_runningSportZeroOrNaNSpeed_rendersPlaceholderWithoutCrash() {
        val lap1 = LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 60, distanceTotalM = 0.0, speedAverageMps = 0.0)
        val lap2 = LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 60, distanceTotalM = 0.0, speedAverageMps = Double.NaN)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                Surface {
                    DeleteLapConfirmationDialog(
                        currentLap = lap1,
                        allLaps = listOf(lap1, lap2),
                        isRunningSport = true,
                        onConfirm = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("--").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2816.1")
    fun deleteLapConfirmationDialog_cyclingSport_rendersSpeedDirectlyInKmPerHour() {
        // 200s / 2000m combined -> 10.0 m/s -> 36.0 km/h
        val lap1 = LapData(id = 1L, workoutId = 10L, lapNr = 1L, timeTotalS = 100, distanceTotalM = 1000.0, speedAverageMps = 10.0)
        val lap2 = LapData(id = 2L, workoutId = 10L, lapNr = 2L, timeTotalS = 100, distanceTotalM = 1000.0, speedAverageMps = 10.0)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    DeleteLapConfirmationDialog(
                        currentLap = lap1,
                        allLaps = listOf(lap1, lap2),
                        isRunningSport = false,
                        onConfirm = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("36", substring = true).assertIsDisplayed()
    }
}
