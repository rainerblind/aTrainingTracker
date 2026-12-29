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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI tests verifying [SportTypeSelector] inline lock badge visibility,
 * `BIKE, RUN, OTHER` left-to-right icon ordering, icon-anchored sub-sport dropdown menu, direct
 * zero-sub-type selection, closed-state active sub-sport badge, and Rule 8.5 Light EN (`100%`) /
 * Dark DE (`130%`) visual capture (`REQ-SEN-043.3`, `REQ-TRK-104`, `ATT-10471`, `ATT-10557`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi")
class SportTypeSelectorUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun stackBitmapsVertically(
        top: Bitmap,
        bottom: Bitmap,
        backgroundColor: Int,
        gapPx: Int = 24
    ): Bitmap {
        val width = maxOf(top.width, bottom.width)
        val height = top.height + gapPx + bottom.height
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(backgroundColor)
        canvas.drawBitmap(top, ((width - top.width) / 2f), 0f, null)
        canvas.drawBitmap(bottom, ((width - bottom.width) / 2f), (top.height + gapPx).toFloat(), null)
        return out
    }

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
    fun sportTypeSelector_iconOrderDropdownSelectionZeroSubTypeDirectAndClosedBadge_tstTrk104_1() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val subSportsByBase = mapOf(
            BSportType.BIKE to listOf(
                SimpleSportTypeInfo(3L, "Bike", BSportType.BIKE),
                SimpleSportTypeInfo(6L, "Gravel", BSportType.BIKE),
                SimpleSportTypeInfo(5L, "MTB", BSportType.BIKE)
            ),
            BSportType.RUN to listOf(
                SimpleSportTypeInfo(2L, "Run", BSportType.RUN),
                SimpleSportTypeInfo(7L, "Hike", BSportType.RUN),
                SimpleSportTypeInfo(4L, "Walk", BSportType.RUN)
            ),
            BSportType.UNKNOWN to listOf(
                SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN)
            )
        )
        val baseTaps = mutableListOf<BSportType>()
        val detailedTaps = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 1. Primary interactive selector: Gravel explicitly locked under BIKE
                        SportTypeSelector(
                            currentSport = BSportType.BIKE,
                            isUserSportLocked = true,
                            subSportsByBaseSport = subSportsByBase,
                            activeSportTypeId = 6L,
                            explicitUserSportTypeId = 6L,
                            onSportSelected = { baseTaps.add(it) },
                            onDetailedSportSelected = { detailedTaps.add(it) }
                        )
                        HorizontalDivider()
                        // 2. Auto-detected MTB via sensor under BIKE -> closed badge shows Check + MTB
                        SportTypeSelector(
                            currentSport = BSportType.BIKE,
                            isUserSportLocked = false,
                            subSportsByBaseSport = subSportsByBase,
                            activeSportTypeId = 5L,
                            explicitUserSportTypeId = null,
                            onSportSelected = {},
                            onDetailedSportSelected = {}
                        )
                        HorizontalDivider()
                        // 3. Base OTHER active (<= 1 option) -> no extra sub-sport badge or menu
                        SportTypeSelector(
                            currentSport = BSportType.UNKNOWN,
                            isUserSportLocked = false,
                            subSportsByBaseSport = subSportsByBase,
                            activeSportTypeId = 1L,
                            explicitUserSportTypeId = null,
                            onSportSelected = {},
                            onDetailedSportSelected = {}
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()

        // (a) Verify BIKE, RUN, OTHER left-to-right icon order on selector #1
        val bikeBounds = composeTestRule.onAllNodesWithTag("sport_item_bike")[0].getUnclippedBoundsInRoot()
        val runBounds = composeTestRule.onAllNodesWithTag("sport_item_run")[0].getUnclippedBoundsInRoot()
        val otherBounds = composeTestRule.onAllNodesWithTag("sport_item_unknown")[0].getUnclippedBoundsInRoot()
        assertTrue("BIKE must be left of RUN ($bikeBounds vs $runBounds)", bikeBounds.left < runBounds.left)
        assertTrue("RUN must be left of OTHER ($runBounds vs $otherBounds)", runBounds.left < otherBounds.left)

        // (b) Legacy horizontal chip strip must NOT exist
        assertEquals(0, composeTestRule.onAllNodesWithTag("sub_sport_selector_row").fetchSemanticsNodes().size)

        // (c) Dropdown chevron affordance appears ONLY on icons with > 1 sport (BIKE & RUN, NOT OTHER)
        assertEquals(3, composeTestRule.onAllNodesWithTag("sport_dropdown_chevron_bike", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(3, composeTestRule.onAllNodesWithTag("sport_dropdown_chevron_run", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("sport_dropdown_chevron_unknown", useUnmergedTree = true).fetchSemanticsNodes().size)

        // (d) Closed-state active sub-sport badges visible strictly for selectors #1 (Gravel locked) and #2 (MTB auto)
        assertEquals(2, composeTestRule.onAllNodesWithTag("active_sub_sport_badge").fetchSemanticsNodes().size)
        val lockedCd = context.getString(R.string.sport_type_sub_locked_tap_to_clear_cd)
        val autoCd = context.getString(R.string.sport_type_sub_auto_detected_cd)
        composeTestRule.onNode(hasText("Gravel") and hasStateDescription(lockedCd)).assertIsDisplayed()
        composeTestRule.onNode(hasText("MTB") and hasStateDescription(autoCd)).assertIsDisplayed()

        // Capture closed-state Light EN bitmap before opening dropdown
        val closedBitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()

        // (e) Tapping OTHER (<= 1 sport) selects directly without opening a menu
        composeTestRule.onAllNodesWithTag("sport_item_unknown")[0].performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(BSportType.UNKNOWN), baseTaps)
        assertEquals(0, composeTestRule.onAllNodesWithTag("sub_sport_dropdown_menu_unknown").fetchSemanticsNodes().size)

        // (f) Tapping BIKE opens anchored dropdown showing main sport Bike above Gravel & MTB
        composeTestRule.onAllNodesWithTag("sport_item_bike")[0].performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sub_sport_dropdown_menu_bike").assertIsDisplayed()
        val mainBounds = composeTestRule.onNodeWithTag("sub_sport_menu_main_bike").assertIsDisplayed().getUnclippedBoundsInRoot()
        val gravelBounds = composeTestRule.onNodeWithTag("sub_sport_menu_item_6").assertIsDisplayed().getUnclippedBoundsInRoot()
        val mtbBounds = composeTestRule.onNodeWithTag("sub_sport_menu_item_5").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Main sport Bike must appear above Gravel ($mainBounds vs $gravelBounds)", mainBounds.top < gravelBounds.top)
        assertTrue("Gravel must appear above MTB ($gravelBounds vs $mtbBounds)", gravelBounds.top < mtbBounds.top)

        // Capture open BIKE dropdown popup & save combined closed + open EN Light PNG
        val openPopupBitmap = composeTestRule.onNode(isPopup()).captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = stackBitmapsVertically(closedBitmap, openPopupBitmap, Color.WHITE),
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10557_sport_dropdown_en_light.png"
        )

        // (g) Selecting sub-type MTB invokes onDetailedSportSelected(5L) and closes menu
        composeTestRule.onNodeWithTag("sub_sport_menu_item_5").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(5L), detailedTaps)
        assertEquals(0, composeTestRule.onAllNodesWithTag("sub_sport_dropdown_menu_bike").fetchSemanticsNodes().size)

        // (h) Re-open BIKE dropdown and select main sport Bike -> invokes onSportSelected(BIKE) and closes menu
        composeTestRule.onAllNodesWithTag("sport_item_bike")[0].performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sub_sport_menu_main_bike").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(BSportType.UNKNOWN, BSportType.BIKE), baseTaps)
        assertEquals(0, composeTestRule.onAllNodesWithTag("sub_sport_dropdown_menu_bike").fetchSemanticsNodes().size)

        // (i) Tapping inactive RUN icon immediately opens RUN dropdown with Run + Hike + Walk
        composeTestRule.onAllNodesWithTag("sport_item_run")[0].performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sub_sport_dropdown_menu_run").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sub_sport_menu_main_run").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sub_sport_menu_item_7").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(5L, 7L), detailedTaps)
        assertEquals(0, composeTestRule.onAllNodesWithTag("sub_sport_dropdown_menu_run").fetchSemanticsNodes().size)
    }

    @Test
    @Tst("TST-TRK-104.2")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h640dp-night-xxhdpi")
    fun sportTypeSelector_germanStressLocaleDark130PctDropdownAndClosed_tstTrk104_2() {
        val subSportsByBaseDe = mapOf(
            BSportType.BIKE to listOf(
                SimpleSportTypeInfo(3L, "Radeln", BSportType.BIKE),
                SimpleSportTypeInfo(6L, "Gravel", BSportType.BIKE),
                SimpleSportTypeInfo(20L, "Indoor-Radfahren", BSportType.BIKE),
                SimpleSportTypeInfo(5L, "MTB", BSportType.BIKE),
                SimpleSportTypeInfo(21L, "Rennrad", BSportType.BIKE)
            ),
            BSportType.RUN to listOf(
                SimpleSportTypeInfo(4L, "Gehen", BSportType.RUN),
                SimpleSportTypeInfo(2L, "Laufen", BSportType.RUN),
                SimpleSportTypeInfo(7L, "Wandern", BSportType.RUN)
            ),
            BSportType.UNKNOWN to listOf(
                SimpleSportTypeInfo(1L, "Andere", BSportType.UNKNOWN)
            )
        )
        val detailedTaps = mutableListOf<Long>()

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // 1. German BIKE with explicit long sub-sport Indoor-Radfahren
                            SportTypeSelector(
                                currentSport = BSportType.BIKE,
                                isUserSportLocked = true,
                                subSportsByBaseSport = subSportsByBaseDe,
                                activeSportTypeId = 20L,
                                explicitUserSportTypeId = 20L,
                                onSportSelected = {},
                                onDetailedSportSelected = { detailedTaps.add(it) }
                            )
                            HorizontalDivider()
                            // 2. German RUN with auto-detected Wandern
                            SportTypeSelector(
                                currentSport = BSportType.RUN,
                                isUserSportLocked = false,
                                subSportsByBaseSport = subSportsByBaseDe,
                                activeSportTypeId = 7L,
                                explicitUserSportTypeId = null,
                                onSportSelected = {},
                                onDetailedSportSelected = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag("sub_sport_selector_row").fetchSemanticsNodes().size)
        assertEquals(2, composeTestRule.onAllNodesWithTag("active_sub_sport_badge").fetchSemanticsNodes().size)
        val closedBitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()

        // Open German BIKE dropdown at 130% font scale and verify main sport + all 4 sub-types
        composeTestRule.onAllNodesWithTag("sport_item_bike")[0].performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sub_sport_dropdown_menu_bike").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sub_sport_menu_main_bike").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sub_sport_menu_item_6").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sub_sport_menu_item_20").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sub_sport_menu_item_5").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sub_sport_menu_item_21").assertIsDisplayed()

        val openPopupBitmap = composeTestRule.onNode(isPopup()).captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = stackBitmapsVertically(closedBitmap, openPopupBitmap, Color.rgb(18, 18, 18)),
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10557_sport_dropdown_de_dark_130.png"
        )

        composeTestRule.onNodeWithTag("sub_sport_menu_item_21").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(21L), detailedTaps)
        assertEquals(0, composeTestRule.onAllNodesWithTag("sub_sport_dropdown_menu_bike").fetchSemanticsNodes().size)
    }
}
