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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.getControlTabTitle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI tests verifying non-interactive "Saving workout…" transition
 * state in [ControlTrackingButton] and [getControlTabTitle], plus Rule 8.5 Light/AMOLED EN (`100%`)
 * and Dark DE (`130%`, `w360dp`) PNG captures (`REQ-TRK-109.3`, `TST-TRK-109.3`, `ATT-10728`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
class ControlTrackingSavingStateUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-TRK-109.3")
    fun testSavingWorkoutState_hidesStartButtonAndRendersLocalizedSpinnerWithoutWrap_tstTrk109_3() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val savingLabel = context.getString(R.string.saving_workout)
        val savingTabLabel = context.getString(R.string.saving_workout_tab)
        val startLabel = context.getString(R.string.start_tracking)
        var startClicks = 0

        composeTestRule.setContent {
            Column(modifier = Modifier.fillMaxWidth()) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = getControlTabTitle(TrackingMode.READY, isStopping = true),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("ControlTabTitleLight")
                            )
                            HorizontalDivider()
                            ControlTrackingButton(
                                mode = TrackingMode.READY,
                                isStopping = true,
                                onStart = { startClicks++ },
                                onPause = {},
                                onResume = {},
                                onStop = {}
                            )
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = getControlTabTitle(TrackingMode.READY, isStopping = true),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            HorizontalDivider()
                            ControlTrackingButton(
                                mode = TrackingMode.READY,
                                isStopping = true,
                                onStart = { startClicks++ },
                                onPause = {},
                                onResume = {},
                                onStop = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ControlTabTitleLight").assertIsDisplayed()
        assertEquals(2, composeTestRule.onAllNodesWithText(savingTabLabel).fetchSemanticsNodes().size)
        assertEquals(2, composeTestRule.onAllNodesWithText(savingLabel).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText(startLabel).fetchSemanticsNodes().size)

        // Saving indicator must be non-interactive (no click action; tapping cannot re-trigger Start)
        composeTestRule.onAllNodesWithText(savingLabel)[0].assert(!hasClickAction())
        composeTestRule.onNodeWithTag(CONTROL_SAVING_WORKOUT_TEST_TAG, useUnmergedTree = false)
        composeTestRule.onAllNodesWithText(savingLabel)[0].performClick()
        assertEquals("Tapping saving state must never invoke onStart", 0, startClicks)

        val enBitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = enBitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10728_saving_state_en_light_amoled.png"
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h640dp-xxhdpi")
    @Tst("TST-TRK-109.3")
    fun testSavingWorkoutState_germanDark130FontScale_capturesVisualAuditPng() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val savingLabelDe = context.getString(R.string.saving_workout)
        val savingTabDe = context.getString(R.string.saving_workout_tab)
        val startLabelDe = context.getString(R.string.start_tracking)
        var startClicks = 0

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = getControlTabTitle(TrackingMode.READY, isStopping = true),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("ControlTabTitleDe")
                            )
                            HorizontalDivider()
                            ControlTrackingButton(
                                mode = TrackingMode.READY,
                                isStopping = true,
                                onStart = { startClicks++ },
                                onPause = {},
                                onResume = {},
                                onStop = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ControlTabTitleDe").assertIsDisplayed()
        composeTestRule.onNodeWithText(savingTabDe).assertIsDisplayed()
        composeTestRule.onNodeWithText(savingLabelDe).assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText(startLabelDe).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag(CONTROL_SAVING_WORKOUT_TEST_TAG).assert(!hasClickAction())
        composeTestRule.onNodeWithTag(CONTROL_SAVING_WORKOUT_TEST_TAG).performClick()
        assertEquals(0, startClicks)

        val deBitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = deBitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10728_saving_state_de_dark_130.png"
        )
    }
}
