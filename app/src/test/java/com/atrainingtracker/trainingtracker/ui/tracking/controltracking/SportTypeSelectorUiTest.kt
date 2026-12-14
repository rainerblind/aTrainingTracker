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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI tests verifying [SportTypeSelector] inline lock badge visibility,
 * tap callback dispatch, and Rule 8.5 Light/Dark + German (`de`) visual capture (`REQ-SEN-043.3`,
 * `TST-SEN-043.3`, `ATT-10471`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi")
class SportTypeSelectorUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-SEN-043.3")
    fun sportTypeSelector_showsLockBadgeStrictlyWhenLocked_andDispatchesRetap() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tappedSports = mutableListOf<BSportType>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Top: Unlocked Auto (BIKE) — zero lock indicators
                        SportTypeSelector(
                            currentSport = BSportType.BIKE,
                            isUserSportLocked = false,
                            onSportSelected = { tappedSports.add(it) }
                        )
                        HorizontalDivider()
                        // Bottom: Manually locked (RUN) — single inline lock indicator
                        SportTypeSelector(
                            currentSport = BSportType.RUN,
                            isUserSportLocked = true,
                            onSportSelected = { tappedSports.add(it) }
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(1, composeTestRule.onAllNodesWithTag("sport_lock_indicator", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("sport_lock_indicator", useUnmergedTree = true).assertIsDisplayed()

        // Click the real locked SportItem node (matched by label + locked stateDescription + click action)
        val runLabel = context.getString(R.string.sport_type_run)
        val bikeLabel = context.getString(R.string.sport_type_bike)
        val lockedDescription = context.getString(R.string.sport_type_lock_tap_to_auto_cd)

        composeTestRule.onNode(
            hasText(bikeLabel) and hasStateDescription(lockedDescription)
        ).assertDoesNotExist()

        composeTestRule.onNode(
            hasText(runLabel) and hasStateDescription(lockedDescription) and hasClickAction()
        ).assertIsDisplayed().performClick()
        assertEquals(listOf(BSportType.RUN), tappedSports)

        // Click an unlocked SportItem node in the top row -> dispatches BSportType.BIKE
        composeTestRule.onAllNodes(hasText(bikeLabel) and hasClickAction())[0].performClick()
        assertEquals(listOf(BSportType.RUN, BSportType.BIKE), tappedSports)

        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10471_sport_lock_selector.png"
        )
    }

    @Test
    @Tst("TST-SEN-043.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h640dp-night-xxhdpi")
    fun sportTypeSelector_darkModeGermanLocale_rendersCleanlyWithoutWrapping() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SportTypeSelector(
                            currentSport = BSportType.RUN,
                            isUserSportLocked = true,
                            onSportSelected = {}
                        )
                        HorizontalDivider()
                        SportTypeSelector(
                            currentSport = BSportType.UNKNOWN,
                            isUserSportLocked = true,
                            onSportSelected = {}
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(2, composeTestRule.onAllNodesWithTag("sport_lock_indicator", useUnmergedTree = true).fetchSemanticsNodes().size)
        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10471_sport_lock_selector_de_dark.png"
        )
    }

    @Test
    @Tst("TST-TRK-104.1")
    fun subSportSelector_visibilityStatesSelectionClearAndVisualCapture_tstTrk104_1() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bikeSubSports = listOf(
            SimpleSportTypeInfo(3L, "Bike", BSportType.BIKE),
            SimpleSportTypeInfo(6L, "Gravel", BSportType.BIKE),
            SimpleSportTypeInfo(5L, "MTB", BSportType.BIKE)
        )
        val singleOtherSport = listOf(SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN))
        val detailedTaps = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 1. Explicit detailed selection (Gravel locked)
                        SportTypeSelector(
                            currentSport = BSportType.BIKE,
                            isUserSportLocked = true,
                            subSports = bikeSubSports,
                            activeSportTypeId = 6L,
                            explicitUserSportTypeId = 6L,
                            onSportSelected = {},
                            onDetailedSportSelected = { detailedTaps.add(it) }
                        )
                        HorizontalDivider()
                        // 2. Auto-detected detailed selection via sensor (MTB auto)
                        SportTypeSelector(
                            currentSport = BSportType.BIKE,
                            isUserSportLocked = false,
                            subSports = bikeSubSports,
                            activeSportTypeId = 5L,
                            explicitUserSportTypeId = null,
                            onSportSelected = {},
                            onDetailedSportSelected = { detailedTaps.add(it) }
                        )
                        HorizontalDivider()
                        // 3. Single active sport (<= 1) -> extra sub-sport row omitted
                        SportTypeSelector(
                            currentSport = BSportType.UNKNOWN,
                            isUserSportLocked = false,
                            subSports = singleOtherSport,
                            activeSportTypeId = null,
                            explicitUserSportTypeId = null,
                            onSportSelected = {},
                            onDetailedSportSelected = { detailedTaps.add(it) }
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        // Strictly 2 sub-sport rows rendered (3rd selector with <= 1 sport omits strip)
        assertEquals(2, composeTestRule.onAllNodesWithTag("sub_sport_selector_row").fetchSemanticsNodes().size)
        assertEquals(1, composeTestRule.onAllNodesWithTag("sub_sport_lock_indicator", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, composeTestRule.onAllNodesWithTag("sub_sport_auto_indicator", useUnmergedTree = true).fetchSemanticsNodes().size)

        val lockedCd = context.getString(R.string.sport_type_sub_locked_tap_to_clear_cd)
        val autoCd = context.getString(R.string.sport_type_sub_auto_detected_cd)

        composeTestRule.onNode(hasText("Gravel") and hasStateDescription(lockedCd) and hasClickAction())
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNode(hasText("MTB") and hasStateDescription(autoCd) and hasClickAction())
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf(6L, 5L), detailedTaps)

        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10490_sub_sport_selector_en_light.png"
        )
    }

    @Test
    @Tst("TST-TRK-104.2")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h640dp-night-xxhdpi")
    fun subSportSelector_germanStressLocaleDarkAndScrollableChips_tstTrk104_2() {
        val bikeSubSportsDe = listOf(
            SimpleSportTypeInfo(3L, "Fahrrad", BSportType.BIKE),
            SimpleSportTypeInfo(6L, "Gravel", BSportType.BIKE),
            SimpleSportTypeInfo(5L, "MTB", BSportType.BIKE),
            SimpleSportTypeInfo(20L, "Indoor-Radfahren", BSportType.BIKE),
            SimpleSportTypeInfo(21L, "Rennrad", BSportType.BIKE)
        )
        val runSubSportsDe = listOf(
            SimpleSportTypeInfo(4L, "Gehen", BSportType.RUN),
            SimpleSportTypeInfo(2L, "Laufen", BSportType.RUN),
            SimpleSportTypeInfo(7L, "Wandern", BSportType.RUN)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 5 German bike sub-sports in scrollable LazyRow with explicit lock
                        SportTypeSelector(
                            currentSport = BSportType.BIKE,
                            isUserSportLocked = true,
                            subSports = bikeSubSportsDe,
                            activeSportTypeId = 6L,
                            explicitUserSportTypeId = 6L,
                            onSportSelected = {},
                            onDetailedSportSelected = {}
                        )
                        HorizontalDivider()
                        // 3 German run sub-sports centered with auto-detected Wandern
                        SportTypeSelector(
                            currentSport = BSportType.RUN,
                            isUserSportLocked = false,
                            subSports = runSubSportsDe,
                            activeSportTypeId = 7L,
                            explicitUserSportTypeId = null,
                            onSportSelected = {},
                            onDetailedSportSelected = {}
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(2, composeTestRule.onAllNodesWithTag("sub_sport_selector_row").fetchSemanticsNodes().size)
        assertEquals(1, composeTestRule.onAllNodesWithTag("sub_sport_lock_indicator", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, composeTestRule.onAllNodesWithTag("sub_sport_auto_indicator", useUnmergedTree = true).fetchSemanticsNodes().size)

        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10490_sub_sport_selector_de_dark.png"
        )
    }
}
