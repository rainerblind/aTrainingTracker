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

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

private const val MAX_LAYOUT_SHIFT_DP = 2.0f
private const val SAMPLE_HR_BPM = 54
private const val SAMPLE_STAB_REMAINING_SEC = 10
private const val SAMPLE_MEAS_REMAINING_SEC = 34
private const val SAMPLE_BEAT_COUNT = 26
private const val SAMPLE_HIGH_ARTIFACT_PCT = 8.4
private const val SAMPLE_EXT_ELAPSED_SEC = 15
private const val SAMPLE_EXT_ETA_SEC = 18
private const val SAMPLE_EXT_ARTIFACT_PCT = 4.6
private const val SCREENSHOT_PANEL_HEIGHT_DP = 820
private val STRESS_LOCALES_ALL = listOf("en", "de", "pl", "fr", "es")

/**
 * Behavioral Compose UI layout-stability, locked Posture & Duration continuity, below-wellness
 * warning placement, `360.dp @ 1.0x/1.3x` stress-locale overflow, and Light/Dark EN/DE screenshot
 * tests for `ATT-10165` (`REQ-PER-032.1`, `REQ-PER-032.2`, `REQ-PER-032.6`, `TST-PER-040.1`,
 * `TST-PER-040.6`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class MorningHrvLayoutStabilityUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun baseActiveWellnessState(
        phase: MorningHrvPhase = MorningHrvPhase.STABILIZING
    ) = MorningHrvUiState(
        phase = phase,
        posture = HrvPosture.SUPINE,
        durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
        remainingSec = if (phase == MorningHrvPhase.STABILIZING) SAMPLE_STAB_REMAINING_SEC else SAMPLE_MEAS_REMAINING_SEC,
        currentHeartRateBpm = SAMPLE_HR_BPM,
        beatCount = SAMPLE_BEAT_COUNT,
        showMorningCheckOnStartScreen = true,
        enableMorningSleepAndWellness = true,
        enableSleepDurationAndQuality = true,
        enableMorningEnergy = true,
        enableMuscleSoreness = true,
        enableContextTags = true
    )

    private fun assertTopDeltaWithinTolerance(label: String, baselineTopDp: Float, currentTopDp: Float) {
        val delta = abs(currentTopDp - baselineTopDp)
        assertTrue(
            "$label shifted morning_hrv_wellness_card.top by $delta dp (baseline=$baselineTopDp, current=$currentTopDp, max=$MAX_LAYOUT_SHIFT_DP dp)",
            delta <= MAX_LAYOUT_SHIFT_DP
        )
    }

    @Test
    @Tst("TST-PER-040.1")
    fun testWellnessCardTopInvariant_acrossStabilizingMeasuringWarningsDropoutAndExtending_TST_PER_040_1() {
        var uiState by mutableStateOf(baseActiveWellnessState(MorningHrvPhase.STABILIZING))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
            }
        }

        val baselineWellnessTop = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot().top.value
        val baselineBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot().height.value

        // 1. STABILIZING -> MEASURING (t = 15s)
        uiState = baseActiveWellnessState(MorningHrvPhase.MEASURING)
        composeTestRule.waitForIdle()
        val measuringTop = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot().top.value
        val measuringBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .getUnclippedBoundsInRoot().height.value
        assertTopDeltaWithinTolerance("STABILIZING->MEASURING", baselineWellnessTop, measuringTop)
        assertTopDeltaWithinTolerance("PinnedBar height MEASURING", baselineBarHeight, measuringBarHeight)

        // 2. MEASURING + highArtifactWarning (in-place amber override in PinnedLiveHrvBar)
        uiState = uiState.copy(highArtifactWarning = true, artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT)
        composeTestRule.waitForIdle()
        val highArtifactTop = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot().top.value
        val highArtifactBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .getUnclippedBoundsInRoot().height.value
        assertTopDeltaWithinTolerance("MEASURING+highArtifactWarning", baselineWellnessTop, highArtifactTop)
        assertTopDeltaWithinTolerance("PinnedBar height highArtifactWarning", baselineBarHeight, highArtifactBarHeight)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_phase_badge")
            .assertTextContains(context.getString(R.string.morning_hrv_pinned_phase_high_artifacts), substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_warning_telemetry")
            .assertIsDisplayed()
            .assertTextContains(
                context.getString(R.string.morning_hrv_pinned_artifact_strap_hint, SAMPLE_HIGH_ARTIFACT_PCT),
                substring = false
            )

        // 3. MEASURING + RR signal lost + optical PPI guidance + error banner
        uiState = uiState.copy(
            isRrStreamAvailable = false,
            isOpticalPpiSession = true,
            errorMessageResId = R.string.morning_hrv_error_no_rr
        )
        composeTestRule.waitForIdle()
        val dropoutTop = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot().top.value
        val dropoutBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .getUnclippedBoundsInRoot().height.value
        assertTopDeltaWithinTolerance("MEASURING+dropout+error+optical", baselineWellnessTop, dropoutTop)
        assertTopDeltaWithinTolerance("PinnedBar height dropout", baselineBarHeight, dropoutBarHeight)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_phase_badge")
            .assertTextContains(context.getString(R.string.morning_hrv_pinned_phase_signal_lost), substring = false)

        // 4. MEASURING -> EXTENDING (inline Cancel + Finish now in Row 1, zero 3rd row)
        uiState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
        )
        composeTestRule.waitForIdle()
        val extendingTop = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot().top.value
        val extendingBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .getUnclippedBoundsInRoot().height.value
        assertTopDeltaWithinTolerance("MEASURING->EXTENDING", baselineWellnessTop, extendingTop)
        assertTopDeltaWithinTolerance("PinnedBar height EXTENDING", baselineBarHeight, extendingBarHeight)
        composeTestRule.onNodeWithTag("morning_hrv_pinned_cancel_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_finish_now_button").assertIsDisplayed()
    }

    @Test
    @Tst("TST-PER-040.1")
    fun testPostureDurationCard_autoCollapsesAndLocksOnMeasuringEntry_zeroVerticalShift_TST_PER_040_1() {
        var uiState by mutableStateOf(baseActiveWellnessState(MorningHrvPhase.STABILIZING))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
            }
        }

        val collapsedTop = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot().top.value

        // Expand during STABILIZING
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertIsDisplayed()

        // Transition to MEASURING auto-collapses back to exact 1-line summary height & locks
        uiState = baseActiveWellnessState(MorningHrvPhase.MEASURING)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_locked_icon").assertIsDisplayed()
        val measuringLockedTop = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot().top.value
        assertTopDeltaWithinTolerance("Auto-collapsed MEASURING vs collapsed STABILIZING", collapsedTop, measuringLockedTop)

        // Tap locked card in MEASURING -> stays collapsed
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()

        // EXTENDING keeps locked card at identical position
        uiState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_locked_icon").assertIsDisplayed()
        val extendingLockedTop = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot().top.value
        assertTopDeltaWithinTolerance("EXTENDING locked vs collapsed STABILIZING", collapsedTop, extendingLockedTop)
    }

    @Test
    @Tst("TST-PER-040.1")
    fun testActiveWarningsAndAutoSavedBanner_renderBelowWellnessWithoutShiftingInputs_TST_PER_040_1() {
        var uiState by mutableStateOf(
            baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
                highArtifactWarning = true,
                artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT,
                isRrStreamAvailable = false,
                isOpticalPpiSession = true,
                errorMessageResId = R.string.morning_hrv_error_no_rr,
                wellnessAutoSavedNoticeResId = R.string.morning_hrv_wellness_auto_saved_banner
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
            }
        }

        val wellnessBoundsBefore = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        // Clearing WellnessAutoSavedBanner on first user edit must not shift MorningWellnessInputCard
        uiState = uiState.copy(wellnessAutoSavedNoticeResId = null)
        composeTestRule.waitForIdle()
        val wellnessBoundsAfterClear = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot()
        assertTopDeltaWithinTolerance(
            "Clearing WellnessAutoSavedBanner",
            wellnessBoundsBefore.top.value,
            wellnessBoundsAfterClear.top.value
        )

        // Scroll to the bottom once so all nodes share the exact same scroll offset when comparing bounds
        composeTestRule.onNodeWithTag("morning_hrv_optical_guidance_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.waitForIdle()

        val wellnessBoundsAtBottom = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .getUnclippedBoundsInRoot()
        val errorBounds = composeTestRule.onNodeWithTag("morning_hrv_error_banner")
            .getUnclippedBoundsInRoot()
        val dropoutBounds = composeTestRule.onNodeWithTag("morning_hrv_rr_dropout_guidance")
            .getUnclippedBoundsInRoot()
        val artifactBounds = composeTestRule.onNodeWithTag("morning_hrv_artifact_warning_card")
            .getUnclippedBoundsInRoot()
        val opticalBounds = composeTestRule.onNodeWithTag("morning_hrv_optical_guidance_card")
            .getUnclippedBoundsInRoot()

        assertTrue(
            "Error banner (${errorBounds.top}) must appear below wellness card (${wellnessBoundsAtBottom.bottom})",
            errorBounds.top.value >= wellnessBoundsAtBottom.bottom.value - 1f
        )
        assertTrue(
            "Dropout guidance (${dropoutBounds.top}) must follow error banner (${errorBounds.bottom})",
            dropoutBounds.top.value >= errorBounds.bottom.value - 1f
        )
        assertTrue(
            "Artifact warning (${artifactBounds.top}) must follow dropout guidance (${dropoutBounds.bottom})",
            artifactBounds.top.value >= dropoutBounds.bottom.value - 1f
        )
        assertTrue(
            "Optical guidance (${opticalBounds.top}) must follow artifact warning (${artifactBounds.bottom})",
            opticalBounds.top.value >= artifactBounds.bottom.value - 1f
        )
    }

    @Test
    @Tst("TST-PER-040.6")
    fun testPinnedLiveBarActiveWarningsAndExtending_stressLocales_360dp_fontScale1_0And1_3_TST_PER_040_6() {
        var activeLocale by mutableStateOf(STRESS_LOCALES_ALL.first())
        var activeFontScale by mutableStateOf(1.0f)
        var activeState by mutableStateOf(baseActiveWellnessState(MorningHrvPhase.MEASURING))

        composeTestRule.setContent {
            val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(
                context,
                activeLocale,
                activeFontScale
            )
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalDensity provides Density(density = baseDensity.density, fontScale = activeFontScale)
            ) {
                Box(modifier = Modifier.width(StressLocaleComposeTestHelper.COMPACT_WIDTH_DP)) {
                    key("$activeLocale-$activeFontScale") {
                        ATrainingTrackerTheme(darkTheme = false) {
                            MorningHrvCheckContent(uiState = activeState, onNavigateBack = {})
                        }
                    }
                }
            }
        }

        for (fontScale in listOf(1.0f, StressLocaleComposeTestHelper.STRESS_FONT_SCALE)) {
            for (localeTag in STRESS_LOCALES_ALL) {
                val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(
                    context,
                    localeTag,
                    fontScale
                )
                // Baseline MEASURING height
                composeTestRule.runOnIdle {
                    activeLocale = localeTag
                    activeFontScale = fontScale
                    activeState = baseActiveWellnessState(MorningHrvPhase.MEASURING)
                }
                composeTestRule.waitForIdle()
                val baseBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                    .getUnclippedBoundsInRoot().height.value

                // MEASURING + highArtifactWarning
                composeTestRule.runOnIdle {
                    activeState = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
                        highArtifactWarning = true,
                        artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT
                    )
                }
                composeTestRule.waitForIdle()
                val highArtBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                    .getUnclippedBoundsInRoot().height.value
                assertTopDeltaWithinTolerance("$localeTag@${fontScale}x highArtifact height", baseBarHeight, highArtBarHeight)
                val highArtPill = localizedContext.getString(R.string.morning_hrv_pinned_phase_high_artifacts)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(highArtPill).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/highArtPill",
                    expectedText = highArtPill
                )
                val cancelText = localizedContext.getString(R.string.morning_hrv_btn_cancel)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(cancelText).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/highArtCancel",
                    expectedText = cancelText
                )

                // EXTENDING (inline Cancel + Finish now)
                composeTestRule.runOnIdle {
                    activeState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
                        extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
                        estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
                        artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
                    )
                }
                composeTestRule.waitForIdle()
                val extBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                    .getUnclippedBoundsInRoot().height.value
                assertTopDeltaWithinTolerance("$localeTag@${fontScale}x EXTENDING height", baseBarHeight, extBarHeight)
                val extendingPill = localizedContext.getString(R.string.morning_hrv_pinned_phase_extending)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(extendingPill).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/extendingPill",
                    expectedText = extendingPill
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(cancelText).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/extendingCancel",
                    expectedText = cancelText
                )
                val finishNowText = localizedContext.getString(R.string.morning_hrv_btn_finish_now)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(finishNowText).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/extendingFinishNow",
                    expectedText = finishNowText
                )
            }
        }
    }

    @Test
    @Tst("TST-PER-040.6")
    @Config(sdk = [34], qualifiers = "en-rUS-w900dp-h900dp-xhdpi")
    fun testCaptureLayoutStabilityStatesEnLightDarkScreenshot_ATT_10165() {
        val highArtifactState = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            highArtifactWarning = true,
            artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT
        )
        val extendingState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10165_layout_stability_en",
                panelHeight = SCREENSHOT_PANEL_HEIGHT_DP.dp,
                lightState = highArtifactState,
                darkState = extendingState
            )
        }
        val bmp = composeTestRule.onNodeWithTag("att10165_layout_stability_en")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10165/screenshots/01_robolectric_layout_stability_en.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-PER-040.6")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureLayoutStabilityStatesDeLightDarkScreenshot_ATT_10165() {
        val highArtifactState = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            highArtifactWarning = true,
            artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT
        )
        val extendingState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10165_layout_stability_de",
                panelHeight = SCREENSHOT_PANEL_HEIGHT_DP.dp,
                lightState = highArtifactState,
                darkState = extendingState
            )
        }
        val bmp = composeTestRule.onNodeWithTag("att10165_layout_stability_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10165/screenshots/02_robolectric_layout_stability_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-PER-040.6")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    fun testCaptureBelowWellnessWarningsScrolledDeScreenshot_ATT_10165() {
        val state = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            highArtifactWarning = true,
            artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT,
            wellnessAutoSavedNoticeResId = R.string.morning_hrv_wellness_auto_saved_banner
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = state, onNavigateBack = {})
            }
        }
        composeTestRule.onNodeWithTag("morning_hrv_artifact_warning_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .assertIsDisplayed()
            .let { composeTestRule.onRoot().captureToImage().asAndroidBitmap() }
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10165/screenshots/03_robolectric_below_wellness_warnings_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }
}
