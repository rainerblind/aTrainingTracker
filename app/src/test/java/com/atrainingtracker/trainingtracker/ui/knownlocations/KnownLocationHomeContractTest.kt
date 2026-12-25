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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests verifying Home-Base indicator, clean context menu, and
 * edit-sheet Home toggle (REQ-MAP-034, REQ-MAP-036, TST-MAP-036.4, TST-MAP-038.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class KnownLocationHomeContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun homeItem(): KnownLocationItem = KnownLocationItem(
        id = 15L,
        name = "Home Base",
        altitude = 515.0,
        radius = 150,
        latLng = LatLng(48.13, 11.57),
        hitCount = 25,
        isLocked = true,
        source = ElevationSource.MANUAL_USER,
        isHome = true
    )

    @Tst("TST-MAP-036.4", "TST-MAP-038.3", "TST-UI-2815")
    @Test
    fun testKnownLocationCard_showsHomeTitleIconWithoutRedundantBadgeOrHomeContextMenuItems() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    KnownLocationCard(
                        item = homeItem(),
                        isMetric = true,
                        onEdit = {},
                        onDelete = {},
                        initialShowContextMenu = false
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("location_home_icon_15", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("location_home_badge_15", useUnmergedTree = true).assertDoesNotExist()

        composeTestRule.onNodeWithTag("location_card_15").performTouchInput { longClick() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("location_merge_action_15").assertIsDisplayed()
        composeTestRule.onNodeWithTag("location_delete_action_15").assertIsDisplayed()
        composeTestRule.onNodeWithTag("location_set_home_action_15").assertDoesNotExist()
        composeTestRule.onNodeWithTag("location_clear_home_action_15").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.known_locations_set_home)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.known_locations_remove_home)).assertDoesNotExist()
    }

    @Test
    fun testEditKnownLocationSheetContent_displaysHomeBaseSwitchAndPersistsState() {
        var savedIsHome = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditKnownLocationSheetContent(
                    location = homeItem(),
                    isMetric = true,
                    showMap = false,
                    onConfirm = { _, _, _, _, _, isHome -> savedIsHome = isHome },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.known_locations_home_base)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.save))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue("Saving home location must emit isHome = true", savedIsHome)
    }
}
