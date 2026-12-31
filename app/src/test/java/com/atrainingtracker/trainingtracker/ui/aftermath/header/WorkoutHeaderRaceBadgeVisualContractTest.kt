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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderData
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderTestTags
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & localization contract tests verifying Race badge enforcement in
 * [WorkoutHeader] (`REQ-UI-236`, `TST-UI-195.3`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutHeaderRaceBadgeVisualContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutHeader_rendersRaceBadgeOnlyWhenRaceIsTrue() {
        var isRace by mutableStateOf(true)
        val baseData = WorkoutHeaderData(
            workoutName = "City Marathon",
            formattedDate = "30.12.2026",
            formattedTime = "09:00",
            startTimeS = 1767000000L,
            bSportType = BSportType.RUN,
            sportName = "Running",
            equipmentName = null,
            commute = false,
            trainer = false,
            race = true,
            epic = false,
            source = WorkoutSource.TRACKED,
            uploadToStrava = 0,
            finished = true
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutHeader(
                    data = baseData.copy(race = isRace),
                    onExport = {},
                    onSaveAsRoute = {},
                    onDeleteRequest = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutHeaderTestTags.RACE_BADGE, useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.race_badge), useUnmergedTree = true).assertIsDisplayed()

        isRace = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutHeaderTestTags.RACE_BADGE, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testRaceBadge_usesLocalizedResource() {
        val strings = LocalizationTestCache.getStrings("values", "strings.xml")
        assertNotNull("race_badge string must exist", strings["race_badge"])
        assertTrue("race_badge string must not be blank", strings["race_badge"]!!.isNotBlank())
    }
}
