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

package com.atrainingtracker.trainingtracker.ui.hrv

import com.atrainingtracker.trainingtracker.testing.Tst

import android.content.Context
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val EXTENDING_ELAPSED_SEC = 15
private const val EXTENDING_EST_REMAINING_SEC = 18
private const val EXTENDING_HR_BPM = 53
private const val EXTENDING_BEATS = 72
private const val EXTENDING_ARTIFACT_PCT = 4.6
private const val EXTENDING_PANEL_HEIGHT_DP = 800

/**
 * Behavioral Compose UI, `360.dp @ 1.3x` stress-locale, and visual screenshot verification tests
 * for `ATT-10004` adaptive Morning HRV auto-extension (`EXTENDING`) across both HRV-only
 * `MeasurementPacingCard` and Sleep & Wellness `PinnedLiveHrvBar` (`REQ-PER-032.1`, `REQ-PER-032.6`,
 * `TST-PER-040.1`, `TST-PER-040.6`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class MorningHrvAdaptiveExtensionUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2826.1")
    fun testExtendingHrvOnlyMode_showsExtendingBadgeTimerArtifactRateAndCancelFinishButtons_TST_PER_040_1() {
        var cancelClicks = 0
        var finishNowClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.EXTENDING,
                        durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
                        extensionElapsedSec = EXTENDING_ELAPSED_SEC,
                        estimatedExtensionRemainingSec = EXTENDING_EST_REMAINING_SEC,
                        currentHeartRateBpm = EXTENDING_HR_BPM,
                        beatCount = EXTENDING_BEATS,
                        artifactRatePct = EXTENDING_ARTIFACT_PCT,
                        highArtifactWarning = false,
                        enableMorningSleepAndWellness = false
                    ),
                    onNavigateBack = {},
                    onCancel = { cancelClicks++ },
                    onFinishExtensionNow = { finishNowClicks++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_sensor_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_state_extending, EXTENDING_ELAPSED_SEC)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_extending_timer")
            .assertIsDisplayed()
            .assertTextContains("~${EXTENDING_EST_REMAINING_SEC}s", substring = true)
        composeTestRule.onNodeWithTag("morning_hrv_pacing_progress").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_extending_artifact_rate")
            .assertIsDisplayed()
            .assertTextContains(
                context.getString(R.string.morning_hrv_extending_artifact_rate, EXTENDING_ARTIFACT_PCT, EXTENDING_BEATS),
                substring = true
            )
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_artifact_warning_title))
            .assertDoesNotExist()

        composeTestRule.onNodeWithTag("morning_hrv_extending_cancel_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("morning_hrv_extending_finish_now_button")
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, cancelClicks)
        assertEquals(1, finishNowClicks)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testExtendingPinnedLiveBarMode_showsExtendingBannerArtifactRateButtonsAndScrollsWellness_TST_PER_040_1() {
        var cancelClicks = 0
        var finishNowClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.EXTENDING,
                        durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
                        extensionElapsedSec = EXTENDING_ELAPSED_SEC,
                        estimatedExtensionRemainingSec = EXTENDING_EST_REMAINING_SEC,
                        currentHeartRateBpm = EXTENDING_HR_BPM,
                        beatCount = EXTENDING_BEATS,
                        artifactRatePct = EXTENDING_ARTIFACT_PCT,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        enableMuscleSoreness = true,
                        enableContextTags = true
                    ),
                    onNavigateBack = {},
                    onCancel = { cancelClicks++ },
                    onFinishExtensionNow = { finishNowClicks++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertDoesNotExist()
        val pinnedBefore = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        composeTestRule.onNodeWithTag("morning_hrv_pinned_phase_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_pinned_phase_extending)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_countdown")
            .assertIsDisplayed()
            .assertTextContains("~${EXTENDING_EST_REMAINING_SEC}s", substring = true)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_hr")
            .assertIsDisplayed()
            .assertTextContains("$EXTENDING_HR_BPM bpm", substring = true)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_artifact_rate")
            .assertIsDisplayed()
            .assertTextContains(
                context.getString(R.string.morning_hrv_pinned_artifact_rate, EXTENDING_ARTIFACT_PCT),
                substring = true
            )
        composeTestRule.onNodeWithTag("morning_hrv_pinned_progress").assertIsDisplayed()

        // Scroll wellness below -> pinned bar stays fixed at top
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo()
            .assertIsDisplayed()
        val pinnedAfter = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals(pinnedBefore.top, pinnedAfter.top)
        assertEquals(pinnedBefore.bottom, pinnedAfter.bottom)

        composeTestRule.onNodeWithTag("morning_hrv_pinned_cancel_button").performClick()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_finish_now_button").performClick()
        assertEquals(1, cancelClicks)
        assertEquals(1, finishNowClicks)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testExtendingControls_stressLocales_360dp_fontScale1_3_zeroMidWordWrap_TST_PER_040_6() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(
                        uiState = MorningHrvUiState(
                            phase = MorningHrvPhase.EXTENDING,
                            durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
                            extensionElapsedSec = EXTENDING_ELAPSED_SEC,
                            currentHeartRateBpm = EXTENDING_HR_BPM,
                            beatCount = EXTENDING_BEATS,
                            artifactRatePct = EXTENDING_ARTIFACT_PCT,
                            showMorningCheckOnStartScreen = true,
                            enableMorningSleepAndWellness = true,
                            enableSleepDurationAndQuality = true,
                            enableMorningEnergy = true
                        ),
                        onNavigateBack = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val cancelText = localizedContext.getString(R.string.morning_hrv_btn_cancel)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(cancelText).assertIsDisplayed(),
                    label = "$localeTag/pinnedExtendingCancel",
                    expectedText = cancelText
                )
                val finishNowText = localizedContext.getString(R.string.morning_hrv_btn_finish_now)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(finishNowText).assertIsDisplayed(),
                    label = "$localeTag/pinnedExtendingFinishNow",
                    expectedText = finishNowText
                )
                val artifactText = localizedContext.getString(
                    R.string.morning_hrv_pinned_artifact_rate,
                    EXTENDING_ARTIFACT_PCT
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(artifactText).assertIsDisplayed(),
                    label = "$localeTag/pinnedExtendingArtifactRate",
                    expectedText = artifactText
                )
            }
        )
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testExtendingPacingCardButtons_stressLocales_360dp_fontScale1_3_zeroMidWordWrap_TST_PER_040_6() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(
                        uiState = MorningHrvUiState(
                            phase = MorningHrvPhase.EXTENDING,
                            durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
                            extensionElapsedSec = EXTENDING_ELAPSED_SEC,
                            currentHeartRateBpm = EXTENDING_HR_BPM,
                            beatCount = EXTENDING_BEATS,
                            artifactRatePct = EXTENDING_ARTIFACT_PCT,
                            enableMorningSleepAndWellness = false
                        ),
                        onNavigateBack = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val cancelText = localizedContext.getString(R.string.morning_hrv_btn_cancel)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(cancelText).assertIsDisplayed(),
                    label = "$localeTag/pacingExtendingCancel",
                    expectedText = cancelText
                )
                val finishNowText = localizedContext.getString(R.string.morning_hrv_btn_finish_now)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(finishNowText).assertIsDisplayed(),
                    label = "$localeTag/pacingExtendingFinishNow",
                    expectedText = finishNowText
                )
            }
        )
    }

    @Test
    @Tst("TST-UI-2826.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureExtendingPacingCardDeLightDarkScreenshot_ATT_10004() {
        val extendingState = MorningHrvUiState(
            phase = MorningHrvPhase.EXTENDING,
            durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
            extensionElapsedSec = EXTENDING_ELAPSED_SEC,
            currentHeartRateBpm = EXTENDING_HR_BPM,
            beatCount = EXTENDING_BEATS,
            artifactRatePct = EXTENDING_ARTIFACT_PCT,
            enableMorningSleepAndWellness = false
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10004_extending_pacing_de",
                panelHeight = EXTENDING_PANEL_HEIGHT_DP.dp,
                lightState = extendingState,
                darkState = extendingState
            )
        }

        val bmp = composeTestRule.onNodeWithTag("att10004_extending_pacing_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10004/screenshots/01_robolectric_extending_pacing_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-2826.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureExtendingPinnedBarDeLightDarkScreenshot_ATT_10004() {
        val extendingPinnedState = MorningHrvUiState(
            phase = MorningHrvPhase.EXTENDING,
            durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
            extensionElapsedSec = EXTENDING_ELAPSED_SEC,
            currentHeartRateBpm = EXTENDING_HR_BPM,
            beatCount = EXTENDING_BEATS,
            artifactRatePct = EXTENDING_ARTIFACT_PCT,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10004_extending_pinned_de",
                panelHeight = EXTENDING_PANEL_HEIGHT_DP.dp,
                lightState = extendingPinnedState,
                darkState = extendingPinnedState
            )
        }

        val bmp = composeTestRule.onNodeWithTag("att10004_extending_pinned_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10004/screenshots/02_robolectric_extending_pinned_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }
}
