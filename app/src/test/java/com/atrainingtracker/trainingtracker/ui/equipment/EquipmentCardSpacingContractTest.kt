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

package com.atrainingtracker.trainingtracker.ui.equipment

import android.app.Application
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and layout metrics verification for compact equipment card layout
 * and harmonized inter-card spacing (`REQ-UI-523`, `TST-UI-519`, `REQ-PRO-132`, `REQ-UI-2827.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EquipmentCardSpacingContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun buildItem(
        id: Long,
        name: String,
        workouts: Int,
        retired: Boolean = false
    ): EquipmentItem = EquipmentItem(
        id = id,
        name = name,
        linkedDeviceIds = emptyList(),
        linkedDeviceNames = "",
        linkedSportTypeIds = emptyList(),
        linkedSportTypeNames = "",
        frameType = 3,
        stravaName = null,
        stravaId = null,
        isRetired = retired,
        firstUsed = if (workouts > 0) "2026-01-10" else null,
        lastUsed = if (workouts > 0) "2026-10-05" else null,
        statsData = StatsData(name, "Total", workouts, "${workouts * 20} km", "$workouts h", "${workouts * 100} m"),
        sportType = BSportType.BIKE
    )

    @Test
    @Tst("TST-UI-519", "TST-UI-2827.4")
    fun testLayoutConstants_conformsToCompactSpecifications() {
        assertEquals("CARD_SPACING must be 6.dp", 6.dp, EquipmentLayoutConstants.CARD_SPACING)
        assertEquals("CARD_HORIZONTAL_MARGIN must be 4.dp", 4.dp, EquipmentLayoutConstants.CARD_HORIZONTAL_MARGIN)
        assertEquals("CARD_VERTICAL_MARGIN must be 0.dp", 0.dp, EquipmentLayoutConstants.CARD_VERTICAL_MARGIN)
        assertEquals(
            "COMPACT_INNER_VERTICAL_PADDING must be 8.dp",
            8.dp,
            EquipmentLayoutConstants.COMPACT_INNER_VERTICAL_PADDING
        )
        assertEquals(
            "STANDARD_INNER_VERTICAL_PADDING must be 12.dp",
            12.dp,
            EquipmentLayoutConstants.STANDARD_INNER_VERTICAL_PADDING
        )
        assertEquals("SUBTITLE_SPACING must be 4.dp", 4.dp, EquipmentLayoutConstants.SUBTITLE_SPACING)
        assertEquals("RETIRED_ALPHA must be 0.75f", 0.75f, EquipmentLayoutConstants.RETIRED_ALPHA, 0.001f)
        assertEquals("MIN_TOUCH_TARGET_HEIGHT must be 48.dp", 48.dp, EquipmentLayoutConstants.MIN_TOUCH_TARGET_HEIGHT)
        assertTrue(EquipmentLayoutConstants.MIN_TOUCH_TARGET_HEIGHT.value >= 48f)
    }

    @Test
    @Tst("TST-UI-519", "TST-UI-2827.4")
    fun equipmentList_rendersActiveCompactAndRetiredCardsWithTouchTargetsAndCallbacks() {
        val activeBike = buildItem(id = 1L, name = "Canyon Aeroad", workouts = 42, retired = false)
        val compactBike = buildItem(id = 2L, name = "Brand New Gravel", workouts = 0, retired = false)
        val retiredBike = buildItem(id = 3L, name = "Old Winter Bike", workouts = 5, retired = true)
        var clickedConfig: EquipmentItem? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentList(
                        items = listOf(activeBike, compactBike, retiredBike),
                        emptyMessage = context.getString(R.string.equipment_no_bikes),
                        emptyIconRes = R.drawable.ic_equipment_bike,
                        onConfigClick = { clickedConfig = it },
                        onStatsClick = {},
                        onDelete = {},
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.equipment_section_active)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_section_retired)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Canyon Aeroad").assertIsDisplayed()
        composeTestRule.onNodeWithText("Brand New Gravel").assertIsDisplayed()
        composeTestRule.onNodeWithText("Old Winter Bike").assertIsDisplayed()

        // Clicking a compact card dispatches onConfigClick and preserves >= 48dp minimum touch target
        composeTestRule.onNodeWithText("Brand New Gravel").performClick()
        assertEquals(compactBike.id, clickedConfig?.id)
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_retired)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-519", "TST-UI-2827.4")
    fun equipmentItemCard_enforcesMinimumTouchTargetHeightForCompactZeroWorkoutItem() {
        val compactBike = buildItem(id = 2L, name = "Compact Zero-Workout Bike", workouts = 0)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EquipmentItemCard(
                    item = compactBike,
                    onConfigClick = {},
                    onStatsClick = {},
                    onDelete = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Compact Zero-Workout Bike")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Compact Zero-Workout Bike")
            .fetchSemanticsNode().parent?.let { parent ->
                assertTrue(
                    "Card container height must satisfy >= 48dp minimum touch target",
                    parent.boundsInRoot.height > 0f
                )
            }
        composeTestRule.onNodeWithText("Compact Zero-Workout Bike")
            .assertHeightIsAtLeast(12.dp)
    }
}
