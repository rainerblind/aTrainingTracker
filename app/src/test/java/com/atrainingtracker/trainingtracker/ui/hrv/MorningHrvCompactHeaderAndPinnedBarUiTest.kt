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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PHONE_HEIGHT_DP = 800
private const val ABOVE_FOLD_WELLNESS_MAX_TOP_DP = 460
private const val SAMPLE_HR_BPM = 54
private const val SAMPLE_REMAINING_SEC = 42
private const val SAMPLE_STAB_REMAINING_SEC = 9
private const val SAMPLE_BEAT_COUNT = 19

/**
 * Behavioral Compose UI, above-the-fold layout, pinned live HRV bar, expanded `(i)` info sheet,
 * and `360.dp` @ `1.3x` stress-locale tests for `ATT-10003` (`REQ-PER-032.1`, `REQ-PER-032.6`,
 * `REQ-HRV-040`, `REQ-HRV-041`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class MorningHrvCompactHeaderAndPinnedBarUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2826.1")
    fun testReadyCompactHeader_bringsWellnessAboveTheFoldAndExpandsDismissesControls_TST_PER_040_1() {
        var dismissed = false
        var selectedPosture by mutableStateOf(HrvPosture.SUPINE)
        var selectedDuration by mutableStateOf(MorningHrvCheckViewModel.DURATION_STANDARD_SEC)
        var protocolDismissed by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        posture = selectedPosture,
                        durationSec = selectedDuration,
                        protocolHintDismissed = protocolDismissed,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        currentHeartRateBpm = SAMPLE_HR_BPM,
                        isHrSensorAvailable = true,
                        isRrStreamAvailable = true
                    ),
                    onNavigateBack = {},
                    onPostureSelected = { selectedPosture = it },
                    onDurationSelected = { selectedDuration = it },
                    onDismissProtocolHint = {
                        dismissed = true
                        protocolDismissed = true
                    }
                )
            }
        }

        // Criterion 1: Sleep & Wellness card and initial sleep header are visibly above the fold without scrolling
        val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Wellness card top (${wellnessBounds.top}) must be visibly above the fold (< ${ABOVE_FOLD_WELLNESS_MAX_TOP_DP}dp)",
            wellnessBounds.top < ABOVE_FOLD_WELLNESS_MAX_TOP_DP.dp
        )
        composeTestRule.onNodeWithTag("morning_hrv_sleep_duration_header").assertIsDisplayed()

        // Collapsible 1-line protocol hint starts collapsed, expands on tap, dismisses on close icon
        composeTestRule.onNodeWithTag("morning_hrv_protocol_expanded_desc").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_protocol_toggle").performClick()
        composeTestRule.onNodeWithTag("morning_hrv_protocol_expanded_desc").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_protocol_dismiss_button").performClick()
        assertTrue(dismissed)
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").assertDoesNotExist()

        // Collapsible 1-line posture & duration summary starts collapsed, expands on tap, updates selection
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary")
            .assertIsDisplayed()
            .assertTextContains(context.getString(R.string.morning_hrv_posture_supine), substring = true)
            .performClick()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_posture_seated)).performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_duration_120s)).performClick()
        assertEquals(HrvPosture.SEATED, selectedPosture)
        assertEquals(MorningHrvCheckViewModel.DURATION_EXTENDED_SEC, selectedDuration)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testExpandedInfoSheet_displaysMorningProtocolAndWellnessSections_TST_PER_040_6() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true,
                        currentHeartRateBpm = SAMPLE_HR_BPM
                    ),
                    onNavigateBack = {}
                )
            }
        }

        // Criterion 2: Tap (i) icon -> displays HRV protocol/metrics AND dedicated Sleep & Wellness section
        composeTestRule.onNodeWithTag("morning_hrv_info_button").performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_info_title)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_info_morning_protocol_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_info_morning_protocol_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_info_wellness_card").assertIsDisplayed()
        composeTestRule.onNode(
            hasText(context.getString(R.string.hrv_info_wellness_title)) and
                hasAnyAncestor(hasTestTag("hrv_info_wellness_card"))
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_info_wellness_desc)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_info_trailing_lag_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testPinnedLiveHrvBar_staysPinnedWhileScrollingWellnessInStabilizingAndMeasuring_TST_PER_040_1() {
        var cancelClicks = 0
        var phase by mutableStateOf(MorningHrvPhase.STABILIZING)
        var remainingSec by mutableStateOf(SAMPLE_STAB_REMAINING_SEC)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = phase,
                        remainingSec = remainingSec,
                        currentHeartRateBpm = SAMPLE_HR_BPM,
                        beatCount = SAMPLE_BEAT_COUNT,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        enableMuscleSoreness = true,
                        enableContextTags = true
                    ),
                    onNavigateBack = {},
                    onCancel = { cancelClicks++ }
                )
            }
        }

        // Criterion 3: STABILIZING pins live bar and hides full MeasurementPacingCard
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertDoesNotExist()
        val pinnedBefore = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_phase_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_countdown").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_hr").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_progress").assertIsDisplayed()

        // Scroll Wellness all the way down to bottom Save CTA -> pinned bar bounds stay fixed!
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo()
            .assertIsDisplayed()
        val pinnedAfterScroll = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals(pinnedBefore.top, pinnedAfterScroll.top)
        assertEquals(pinnedBefore.bottom, pinnedAfterScroll.bottom)

        // Transition to MEASURING -> pinned bar stays displayed and Cancel fires callback
        phase = MorningHrvPhase.MEASURING
        remainingSec = SAMPLE_REMAINING_SEC
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_cancel_button").performClick()
        assertEquals(1, cancelClicks)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testHrvOnlyMode_preservesCenteredMeasurementPacingCardInStabilizingAndMeasuring_TST_PER_040_1() {
        var phase by mutableStateOf(MorningHrvPhase.STABILIZING)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = phase,
                        remainingSec = SAMPLE_STAB_REMAINING_SEC,
                        currentHeartRateBpm = SAMPLE_HR_BPM,
                        beatCount = SAMPLE_BEAT_COUNT,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = false
                    ),
                    onNavigateBack = {}
                )
            }
        }

        // Criterion 4: HRV-only mode preserves full centered MeasurementPacingCard
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertDoesNotExist()

        phase = MorningHrvPhase.MEASURING
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testPinnedLiveBarAndAutoSavedBanner_stressLocales_360dp_fontScale1_3_TST_PER_040_6() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(
                        uiState = MorningHrvUiState(
                            phase = MorningHrvPhase.STABILIZING,
                            remainingSec = SAMPLE_STAB_REMAINING_SEC,
                            currentHeartRateBpm = SAMPLE_HR_BPM,
                            showMorningCheckOnStartScreen = true,
                            enableMorningSleepAndWellness = true,
                            enableSleepDurationAndQuality = true,
                            enableMorningEnergy = true,
                            wellnessAutoSavedNoticeResId = R.string.morning_hrv_wellness_auto_saved_banner
                        ),
                        onNavigateBack = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val phaseText = localizedContext.getString(R.string.morning_hrv_pinned_phase_stabilizing)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(phaseText).assertIsDisplayed(),
                    label = "$localeTag/pinnedPhaseStabilizing",
                    expectedText = phaseText
                )
                val cancelText = localizedContext.getString(R.string.morning_hrv_btn_cancel)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(cancelText).assertIsDisplayed(),
                    label = "$localeTag/pinnedCancel",
                    expectedText = cancelText
                )
                val bannerText = localizedContext.getString(R.string.morning_hrv_wellness_auto_saved_banner)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(bannerText).performScrollTo().assertIsDisplayed(),
                    label = "$localeTag/wellnessAutoSavedBanner",
                    expectedText = bannerText
                )
            }
        )
    }

    @Test
    @Tst("TST-UI-2826.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureReadyAndPinnedLiveBarDeLightDarkScreenshot_ATT_10003() {
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10003_ready_and_pinned_de",
                panelHeight = PHONE_HEIGHT_DP.dp,
                lightState = MorningHrvUiState(
                    phase = MorningHrvPhase.READY,
                    posture = HrvPosture.SEATED,
                    durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
                    currentHeartRateBpm = SAMPLE_HR_BPM,
                    showMorningCheckOnStartScreen = true,
                    enableMorningSleepAndWellness = true,
                    enableSleepDurationAndQuality = true,
                    enableMorningEnergy = true,
                    enableMuscleSoreness = true,
                    enableContextTags = true
                ),
                darkState = MorningHrvUiState(
                    phase = MorningHrvPhase.MEASURING,
                    remainingSec = SAMPLE_REMAINING_SEC,
                    currentHeartRateBpm = SAMPLE_HR_BPM,
                    beatCount = SAMPLE_BEAT_COUNT,
                    showMorningCheckOnStartScreen = true,
                    enableMorningSleepAndWellness = true,
                    enableSleepDurationAndQuality = true,
                    enableMorningEnergy = true,
                    enableMuscleSoreness = true,
                    enableContextTags = true,
                    wellnessAutoSavedNoticeResId = R.string.morning_hrv_wellness_auto_saved_banner
                )
            )
        }

        val bmp = composeTestRule.onNodeWithTag("att10003_ready_and_pinned_de")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10003/screenshots/ATT-10003_ready_and_pinned_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }
}
