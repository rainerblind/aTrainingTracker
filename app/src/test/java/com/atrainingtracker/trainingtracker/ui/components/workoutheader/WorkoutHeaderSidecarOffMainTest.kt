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

package com.atrainingtracker.trainingtracker.ui.components.workoutheader

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryPruner
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavioral Compose UI test verifying [WorkoutHeader] executes sidecar availability checks
 * strictly off the Android Main Thread on `Dispatchers.IO` and short-circuits blank `fileBaseName`s
 * (`REQ-STB-056.5`, `TST-STB-056.5`, `REQ-NFR-018`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutHeaderSidecarOffMainTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        workoutHeaderSidecarDispatcher = Dispatchers.IO
        workoutHeaderSidecarChecker = { ctx, baseName -> PolarRawTelemetryPruner.hasSidecar(ctx, baseName) }
    }

    @Tst("TST-STB-056.5")
    @Test
    fun workoutHeader_checksSidecarOffMainThreadAndShowsDiagnosticMenuItem_tstStb056_5() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ranOnMainThread = AtomicBoolean(false)
        val invocationCount = AtomicInteger(0)

        workoutHeaderSidecarChecker = { _, baseName ->
            invocationCount.incrementAndGet()
            if (Looper.myLooper() == Looper.getMainLooper()) {
                ranOnMainThread.set(true)
            }
            baseName == "2026-12-25_083000"
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutHeader(
                    data = WorkoutHeaderData(
                        workoutName = "Morning Ride",
                        formattedDate = "25.12.2026",
                        formattedTime = "08:30",
                        startTimeS = 1_766_651_400L,
                        bSportType = BSportType.BIKE,
                        sportName = "Bike",
                        equipmentName = null,
                        commute = false,
                        trainer = false,
                        uploadToStrava = 0,
                        finished = true,
                        fileBaseName = "2026-12-25_083000"
                    ),
                    menuEnabled = true,
                    onExport = {},
                    onSaveAsRoute = {},
                    onDeleteRequest = {}
                )
            }
        }

        // Unopened overflow menu must not hit disk at all
        assertEquals(0, invocationCount.get())

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.ExportFiles)).performClick()
        val reportLabel = context.getString(R.string.report_raw_sensor_data)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText(reportLabel).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText(reportLabel).assertIsDisplayed()
        assertTrue("hasSidecar must be invoked when overflow menu opens", invocationCount.get() >= 1)
        assertFalse("hasSidecar must NEVER execute on the Android Main Thread", ranOnMainThread.get())
    }

    @Tst("TST-STB-056.5")
    @Test
    fun workoutHeader_shortCircuitsBlankFileBaseNameWithoutSidecarIo_tstStb056_5() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val invocationCount = AtomicInteger(0)
        workoutHeaderSidecarChecker = { _, _ ->
            invocationCount.incrementAndGet()
            true
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutHeader(
                    data = WorkoutHeaderData(
                        workoutName = "No Sidecar Ride",
                        formattedDate = "25.12.2026",
                        formattedTime = "09:00",
                        startTimeS = 1_766_653_200L,
                        bSportType = BSportType.BIKE,
                        sportName = "Bike",
                        equipmentName = null,
                        commute = false,
                        trainer = false,
                        uploadToStrava = 0,
                        finished = true,
                        fileBaseName = "   "
                    ),
                    menuEnabled = true,
                    onExport = {},
                    onSaveAsRoute = {},
                    onDeleteRequest = {}
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.ExportFiles)).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Blank fileBaseName must short-circuit without calling sidecar I/O", 0, invocationCount.get())
    }
}
