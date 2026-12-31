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
 */

package com.atrainingtracker.trainingtracker.ui.aftermath.header

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI & localization contract tests verifying Origin Source badge enforcement
 * in [WorkoutHeader] (`REQ-DAT-017`, `TST-DAT-012.4`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutHeaderSourceBadgeVisualContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutHeader_rendersSourceBadgeForImportedWorkoutsAndOmitsForTracked() {
        var source by mutableStateOf(WorkoutSource.TCX)
        val baseData = WorkoutHeaderData(
            workoutName = "Imported Session",
            formattedDate = "30.12.2026",
            formattedTime = "10:00",
            startTimeS = 1767000000L,
            bSportType = BSportType.BIKE,
            sportName = "Cycling",
            equipmentName = null,
            commute = false,
            trainer = false,
            race = false,
            epic = false,
            source = WorkoutSource.TCX,
            uploadToStrava = 0,
            finished = true
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutHeader(
                    data = baseData.copy(source = source),
                    onExport = {},
                    onSaveAsRoute = {},
                    onDeleteRequest = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val tcxLabel = context.getString(R.string.workout_source_tcx)
        val gpxLabel = context.getString(R.string.workout_source_gpx)
        val fitLabel = context.getString(R.string.workout_source_fit)

        composeTestRule.onNodeWithText(tcxLabel).assertIsDisplayed()

        source = WorkoutSource.GPX
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(gpxLabel).assertIsDisplayed()

        source = WorkoutSource.FIT
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(fitLabel).assertIsDisplayed()

        source = WorkoutSource.TRACKED
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(tcxLabel).assertDoesNotExist()
        composeTestRule.onNodeWithText(gpxLabel).assertDoesNotExist()
        composeTestRule.onNodeWithText(fitLabel).assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testOriginBadge_usesLocalizedResources() {
        val strings = LocalizationTestCache.getStrings("values", "strings.xml")
        assertNotNull("workout_source_tcx must exist", strings["workout_source_tcx"])
        assertNotNull("workout_source_gpx must exist", strings["workout_source_gpx"])
        assertNotNull("workout_source_fit must exist", strings["workout_source_fit"])
    }
}
