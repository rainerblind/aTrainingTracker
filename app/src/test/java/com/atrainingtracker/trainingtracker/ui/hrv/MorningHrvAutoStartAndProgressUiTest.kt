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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

private const val PANEL_HEIGHT_DP = 820
private const val SAMPLE_HR_BPM = 54
private const val SAMPLE_STAB_REMAINING_SEC = 10
private const val SAMPLE_MEAS_REMAINING_SEC = 35
private const val SAMPLE_EXT_ELAPSED_SEC = 15
private const val SAMPLE_EXT_ETA_SEC = 18
private const val SAMPLE_EXT_BEATS = 72
private const val SAMPLE_EXT_ARTIFACT_PCT = 4.6

/**
 * Behavioral Compose UI, `360.dp @ 1.3x` stress-locale (`de`/`pl`/`es`/`fr`), and Light/Dark
 * visual screenshot verification tests for `ATT-10096` (editable Posture & Duration during
 * `STABILIZING`, unified continuous two/three-color progress bar, total countdown, and `~Xs`
 * extension ETA across both `PinnedLiveHrvBar` and `MeasurementPacingCard`)
 * (`REQ-PER-032.1`, `REQ-PER-032.2`, `REQ-PER-032.6`, `TST-PER-040.1`, `TST-PER-040.6`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class MorningHrvAutoStartAndProgressUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2826.1")
    fun testStabilizingPinnedLayout_editsPostureDurationUpdatesUnifiedCountdownAndLocksInMeasuring_AC4_AC5() {
        var phase by mutableStateOf(MorningHrvPhase.STABILIZING)
        var posture by mutableStateOf(HrvPosture.SUPINE)
        var durationSec by mutableStateOf(MorningHrvCheckViewModel.DURATION_STANDARD_SEC)
        var remainingSec by mutableStateOf(SAMPLE_STAB_REMAINING_SEC)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = phase,
                        posture = posture,
                        durationSec = durationSec,
                        remainingSec = remainingSec,
                        currentHeartRateBpm = SAMPLE_HR_BPM,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true
                    ),
                    onNavigateBack = {},
                    onPostureSelected = { posture = it },
                    onDurationSelected = { durationSec = it }
                )
            }
        }

        // Unified countdown: 10 + 60 = 70s, progress = 5/75
        composeTestRule.onNodeWithTag("morning_hrv_pinned_countdown")
            .assertIsDisplayed()
            .assertTextContains("70s", substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_progress")
            .assertIsDisplayed()
            .assertRangeInfoEquals(ProgressBarRangeInfo(5f / 75f, 0f..1f))

        // Posture & Duration card is accessible & editable during STABILIZING
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_posture_seated)).performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_duration_120s)).performClick()
        composeTestRule.waitForIdle()

        assertEquals(HrvPosture.SEATED, posture)
        assertEquals(120, durationSec)
        // Unified countdown & progress dynamically adjust without resetting stabilization: 10 + 120 = 130s, 5/135
        composeTestRule.onNodeWithTag("morning_hrv_pinned_countdown")
            .assertTextContains("130s", substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_progress")
            .assertRangeInfoEquals(ProgressBarRangeInfo(5f / 135f, 0f..1f))

        // Transition to MEASURING auto-collapses & locks posture/duration card in place (zero vertical jump)
        phase = MorningHrvPhase.MEASURING
        remainingSec = 100
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_locked_icon").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary").performClick()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_countdown")
            .assertTextContains("100s", substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_progress")
            .assertRangeInfoEquals(ProgressBarRangeInfo(35f / 135f, 0f..1f))
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testStabilizingAndMeasuringNonWellnessLayout_showsEditableControlsUnifiedCountdownAndProgressBar_AC4_AC5() {
        var phase by mutableStateOf(MorningHrvPhase.STABILIZING)
        var posture by mutableStateOf(HrvPosture.SUPINE)
        var durationSec by mutableStateOf(MorningHrvCheckViewModel.DURATION_STANDARD_SEC)
        var remainingSec by mutableStateOf(SAMPLE_STAB_REMAINING_SEC)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = phase,
                        posture = posture,
                        durationSec = durationSec,
                        remainingSec = remainingSec,
                        currentHeartRateBpm = SAMPLE_HR_BPM,
                        enableMorningSleepAndWellness = false
                    ),
                    onNavigateBack = {},
                    onPostureSelected = { posture = it },
                    onDurationSelected = { durationSec = it }
                )
            }
        }

        // HRV-only MeasurementPacingCard shows unified countdown (70s) and unified progress bar (5/75)
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_countdown")
            .assertIsDisplayed()
            .assertTextContains("70s", substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_pacing_progress")
            .assertIsDisplayed()
            .assertRangeInfoEquals(ProgressBarRangeInfo(5f / 75f, 0f..1f))

        // Editable during STABILIZING
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary").performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_duration_120s)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_countdown")
            .assertTextContains("130s", substring = false)

        // Transition to MEASURING auto-collapses & locks controls while keeping summary visible and progress advancing
        phase = MorningHrvPhase.MEASURING
        remainingSec = 60
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_locked_icon").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary").performClick()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_countdown")
            .assertTextContains("60s", substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_pacing_progress")
            .assertRangeInfoEquals(ProgressBarRangeInfo(75f / 135f, 0f..1f))
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testExtendingBothLayouts_displayEstimatedRemainingEtaAndProportionalAmberProgress_AC6() {
        var wellnessEnabled by mutableStateOf(true)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.EXTENDING,
                        durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
                        extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
                        estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
                        currentHeartRateBpm = SAMPLE_HR_BPM,
                        beatCount = SAMPLE_EXT_BEATS,
                        artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = wellnessEnabled
                    ),
                    onNavigateBack = {}
                )
            }
        }

        // totalSpan = 15 + 60 + (15 + 18) = 108; filled = (15 + 60 + 15) / 108 = 90 / 108
        val expectedRange = ProgressBarRangeInfo(90f / 108f, 0f..1f)

        composeTestRule.onNodeWithTag("morning_hrv_pinned_countdown")
            .assertIsDisplayed()
            .assertTextContains("~${SAMPLE_EXT_ETA_SEC}s", substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_progress")
            .assertIsDisplayed()
            .assertRangeInfoEquals(expectedRange)

        wellnessEnabled = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_extending_timer")
            .assertIsDisplayed()
            .assertTextContains("~${SAMPLE_EXT_ETA_SEC}s", substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_pacing_progress")
            .assertIsDisplayed()
            .assertRangeInfoEquals(expectedRange)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testStabilizingPinnedWithExpandedControls_stressLocales_360dp_fontScale1_3_zeroMidWordWrap_Rule8_5() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { localeTag, _ ->
                key(localeTag) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        MorningHrvCheckContent(
                            uiState = MorningHrvUiState(
                                phase = MorningHrvPhase.STABILIZING,
                                posture = HrvPosture.SUPINE,
                                durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
                                remainingSec = SAMPLE_STAB_REMAINING_SEC,
                                currentHeartRateBpm = SAMPLE_HR_BPM,
                                showMorningCheckOnStartScreen = true,
                                enableMorningSleepAndWellness = true,
                                enableSleepDurationAndQuality = true,
                                enableMorningEnergy = true
                            ),
                            onNavigateBack = {}
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary").performClick()
                composeTestRule.waitForIdle()

                val duration60 = localizedContext.getString(R.string.morning_hrv_duration_60s)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(duration60).assertIsDisplayed(),
                    label = "$localeTag/stabilizingDuration60",
                    expectedText = duration60
                )
                val duration120 = localizedContext.getString(R.string.morning_hrv_duration_120s)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(duration120).assertIsDisplayed(),
                    label = "$localeTag/stabilizingDuration120",
                    expectedText = duration120
                )
                val phaseBadge = localizedContext.getString(R.string.morning_hrv_pinned_phase_stabilizing)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(phaseBadge).assertIsDisplayed(),
                    label = "$localeTag/stabilizingPhaseBadge",
                    expectedText = phaseBadge
                )
            }
        )
    }

    @Test
    @Tst("TST-UI-2826.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureStabilizingPinnedDeLightDarkScreenshot_ATT_10096() {
        val state = MorningHrvUiState(
            phase = MorningHrvPhase.STABILIZING,
            posture = HrvPosture.SUPINE,
            durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
            remainingSec = SAMPLE_STAB_REMAINING_SEC,
            currentHeartRateBpm = SAMPLE_HR_BPM,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10096_stabilizing_pinned_de",
                panelHeight = PANEL_HEIGHT_DP.dp,
                lightState = state,
                darkState = state
            )
        }
        val bmp = composeTestRule.onNodeWithTag("att10096_stabilizing_pinned_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10096/screenshots/01_robolectric_stabilizing_pinned_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-2826.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureMeasuringAndExtendingUnifiedProgressDeLightDarkScreenshot_ATT_10096() {
        val measuringPacingState = MorningHrvUiState(
            phase = MorningHrvPhase.MEASURING,
            posture = HrvPosture.SEATED,
            durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
            remainingSec = SAMPLE_MEAS_REMAINING_SEC,
            currentHeartRateBpm = SAMPLE_HR_BPM,
            beatCount = 24,
            enableMorningSleepAndWellness = false
        )
        val extendingPinnedState = MorningHrvUiState(
            phase = MorningHrvPhase.EXTENDING,
            posture = HrvPosture.SEATED,
            durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            currentHeartRateBpm = SAMPLE_HR_BPM,
            beatCount = SAMPLE_EXT_BEATS,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10096_measuring_and_extending_de",
                panelHeight = PANEL_HEIGHT_DP.dp,
                lightState = measuringPacingState,
                darkState = extendingPinnedState
            )
        }
        val bmp = composeTestRule.onNodeWithTag("att10096_measuring_and_extending_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10096/screenshots/02_robolectric_measuring_and_extending_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }
}
