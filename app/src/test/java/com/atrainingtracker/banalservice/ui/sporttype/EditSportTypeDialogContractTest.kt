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

package com.atrainingtracker.banalservice.ui.sporttype

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI contract tests verifying progressive disclosure, primary field prominence,
 * and Advanced Options encapsulation in [EditSportTypeDialog] (REQ-UI-365.4, TST-UI-328.6, ATT-5821).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditSportTypeDialogContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createEditableItem(): SportTypeItem = SportTypeItem(
        id = 7L,
        name = "Gravel",
        bSportType = BSportType.BIKE,
        minSpeed = 3.0,
        maxSpeed = 15.0,
        stravaName = "GravelRide",
        tcxName = "Biking",
        gcName = "bike",
        gcSubSport = "",
        linkedEquipmentIds = emptyList(),
        linkedEquipmentNames = "",
        isEditable = true,
        firstUsed = null,
        lastUsed = null,
        statsData = StatsData(
            primaryTitle = "",
            secondaryTitle = "",
            totalWorkouts = 0,
            totalDistanceWithUnits = "0 km",
            timeWithUnits = "0:00",
            totalAscentWithUnits = "0 m"
        )
    )

    @Test
    fun testEditSportTypeDialog_progressiveDisclosureAndSaveCallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockViewModel = mockk<SportTypeViewModel>(relaxed = true)
        coEvery { mockViewModel.availableEquipment(any()) } returns emptyList()

        val item = createEditableItem()
        var confirmedItem: SportTypeItem? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditSportTypeDialog(
                    item = item,
                    viewModel = mockViewModel,
                    onDismiss = {},
                    onConfirm = { confirmedItem = it }
                )
            }
        }

        // Primary fields & collapsed Advanced Options accordion are displayed
        composeTestRule.onNodeWithText(context.getString(R.string.name)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.basic_sport_type)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.sport_type_advanced_options))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.sport_type_advanced_options_desc)).assertExists()

        // Speed detection hint is hidden while Advanced Options accordion is collapsed
        val hintText = context.getString(R.string.sport_type_speed_detection_hint)
        composeTestRule.onNodeWithText(hintText).assertDoesNotExist()

        // Expanding Advanced Options reveals the speed detection hint
        composeTestRule.onNodeWithText(context.getString(R.string.sport_type_advanced_options))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(hintText).assertExists()

        // Saving dispatches onConfirm with the item's fields intact
        composeTestRule.onNodeWithText(context.getString(R.string.save))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertNotNull("Save must invoke onConfirm callback", confirmedItem)
        assertEquals("Gravel", confirmedItem!!.name)
        assertEquals(BSportType.BIKE, confirmedItem!!.bSportType)
    }
}
