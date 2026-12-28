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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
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
 * Behavioral Compose UI verification for Equipment UI polish: Strava gear name deduplication,
 * localized frame type labels, [BikeTypeSelector] interactive dropdown selection, German
 * localization (`Radtyp`), and ISO date formatting (`REQ-UI-492`, `TST-UI-492`, `REQ-PRO-132`, `REQ-UI-2827.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EquipmentSensorsUiPolishContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun bikeItem(
        name: String,
        stravaName: String?,
        frameType: Int = 3
    ): EquipmentItem = EquipmentItem(
        id = 1L,
        name = name,
        linkedDeviceIds = emptyList(),
        linkedDeviceNames = "",
        linkedSportTypeIds = emptyList(),
        linkedSportTypeNames = "",
        frameType = frameType,
        stravaName = stravaName,
        stravaId = if (stravaName != null) "b123" else null,
        isRetired = false,
        firstUsed = "2026-03-14",
        lastUsed = "2026-10-01",
        statsData = StatsData(name, "Total", 12, "450 km", "15 h", "3200 m"),
        sportType = BSportType.BIKE
    )

    @Test
    @Tst("TST-UI-492", "TST-UI-2827.4")
    fun equipmentItemCard_deduplicatesIdenticalStravaNameAndShowsDistinctSubtitle() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentItemCard(
                        item = bikeItem(name = "Canyon Ultimate", stravaName = "Canyon Ultimate"),
                        onConfigClick = {},
                        onStatsClick = {},
                        onDelete = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        // Identical Strava gear name must appear once (title only, no duplicate subtitle row)
        composeTestRule.onAllNodesWithText("Canyon Ultimate").assertCountEquals(1)
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_bike_type_road)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-492", "TST-UI-2827.4")
    fun equipmentItemCard_showsDistinctStravaNameSubtitle() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentItemCard(
                        item = bikeItem(name = "Gravel Daily", stravaName = "Strava Diverge", frameType = 2),
                        onConfigClick = {},
                        onStatsClick = {},
                        onDelete = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Gravel Daily").assertIsDisplayed()
        composeTestRule.onNodeWithText("Strava Diverge").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_bike_type_cross)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-492", "TST-UI-2827.4")
    fun bikeTypeSelector_rendersSelectedLabelAndDispatchesDropdownSelection() {
        var selectedType = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    BikeTypeSelector(
                        selectedType = selectedType,
                        onTypeSelected = { selectedType = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val placeholder = context.getString(R.string.equipment_select_bike_type)
        val mtbLabel = context.getString(R.string.equipment_bike_type_mtb)
        val ttLabel = context.getString(R.string.equipment_bike_type_tt)

        composeTestRule.onNodeWithText(placeholder).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(mtbLabel).assertIsDisplayed()
        composeTestRule.onNodeWithText(ttLabel).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertEquals("Selecting TT must dispatch frameType 4", 4, selectedType)
    }

    @Test
    @Tst("TST-UI-492", "TST-UI-2827.4")
    @Config(sdk = [34], qualifiers = "de-rDE")
    fun bikeTypeSelector_germanLocaleUsesRadtypSpellingAndDateFormatting() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    BikeTypeSelector(selectedType = 0, onTypeSelected = {})
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Radtyp").assertIsDisplayed()
        composeTestRule.onNodeWithText("Radtyp auswählen").assertIsDisplayed()
        assertTrue(DateTimeUtils.formatIsoDate("2026-03-14").isNotBlank())
    }
}
