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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI contract tests for [SportTypeCard] in SportTypesTabsScreen.kt
 * verifying REQ-UI-475 and TST-UI-475.2..5 (ATT-5872):
 * - Empty GoldenCheetah mapping suppression (REQ-UI-475.1, TST-UI-475.2).
 * - Default locked sport type display name localization via BSportType.stringResId (REQ-UI-475.2, TST-UI-475.3).
 * - Export identifier array mapping for Strava, TCX, and GC (REQ-UI-475.2, TST-UI-475.3).
 * - Locale-aware ISO-8601 usage date formatting via DateTimeUtils.formatIsoDate (REQ-UI-475.3, TST-UI-475.4).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportTypesTabsScreenContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createStats(workouts: Int = 0): StatsData = StatsData(
        primaryTitle = "Total",
        secondaryTitle = "",
        totalWorkouts = workouts,
        totalDistanceWithUnits = "100 km",
        timeWithUnits = "5:00",
        totalAscentWithUnits = "1200 m"
    )

    @Test
    fun testSportTypeCard_lockedDefaultLocalizesNameSuppressesEmptyGcAndFormatsUsageDate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val lockedRun = SportTypeItem(
            id = 2L,
            name = "RAW_DB_INTERNAL_NAME",
            bSportType = BSportType.RUN,
            minSpeed = 2.0,
            maxSpeed = 6.0,
            stravaName = "Run",
            tcxName = "Running",
            gcName = "",
            gcSubSport = "",
            linkedEquipmentIds = emptyList(),
            linkedEquipmentNames = "",
            isEditable = false,
            firstUsed = "2026-11-11",
            lastUsed = null,
            statsData = createStats(workouts = 3)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SportTypeCard(
                    item = lockedRun,
                    onConfigClick = {},
                    onStatsClick = {},
                    onDelete = {}
                )
            }
        }

        // Default locked sport type uses localized BSportType.stringResId instead of raw DB name
        composeTestRule.onNodeWithText(context.getString(BSportType.RUN.stringResId)).assertIsDisplayed()
        composeTestRule.onNodeWithText("RAW_DB_INTERNAL_NAME").assertDoesNotExist()

        // Empty GC mapping renders TCX-only label (no empty GC suffix)
        val tcxNames = context.resources.getStringArray(R.array.TCX_Sport_Types)
        val tcxOnlyText = context.getString(R.string.mapping_format_tcx, tcxNames[2])
        composeTestRule.onNodeWithText(tcxOnlyText).assertIsDisplayed()

        // Usage date formatted via DateTimeUtils.formatIsoDate
        val formattedDate = DateTimeUtils.formatIsoDate("2026-11-11")
        composeTestRule.onNodeWithText(formattedDate).assertIsDisplayed()
    }

    @Test
    fun testSportTypeCard_editableItemRendersCombinedTcxGcMappingAndDispatchesConfigClick() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val customBike = SportTypeItem(
            id = 9L,
            name = "Gravel Custom",
            bSportType = BSportType.BIKE,
            minSpeed = 4.0,
            maxSpeed = 12.0,
            stravaName = "Ride",
            tcxName = "Biking",
            gcName = "bike",
            gcSubSport = "",
            linkedEquipmentIds = emptyList(),
            linkedEquipmentNames = "",
            isEditable = true,
            firstUsed = null,
            lastUsed = null,
            statsData = createStats(workouts = 0)
        )
        var clickedItem: SportTypeItem? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SportTypeCard(
                    item = customBike,
                    onConfigClick = { clickedItem = it },
                    onStatsClick = {},
                    onDelete = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Gravel Custom").assertIsDisplayed()
        val tcxNames = context.resources.getStringArray(R.array.TCX_Sport_Types)
        val gcNames = context.resources.getStringArray(R.array.GC_Sport_Types)
        val combinedMapping = context.getString(
            R.string.sport_type_file_mapping_format,
            context.getString(R.string.mapping_format_tcx, tcxNames[3]),
            context.getString(R.string.mapping_format_gc, gcNames[3])
        )
        composeTestRule.onNodeWithText(combinedMapping).assertIsDisplayed()

        composeTestRule.onNodeWithText("Gravel Custom").performClick()
        composeTestRule.waitForIdle()
        assertEquals(customBike.id, clickedItem?.id)
    }

    @Test
    fun testSportTypeCard_usageItemDateFormattingIntegration() {
        val formatted = DateTimeUtils.formatIsoDate("2026-11-11")
        assertNotNull("Formatted date must not be null", formatted)
        assertTrue("Formatted date must not be empty", formatted.isNotEmpty())
    }
}
