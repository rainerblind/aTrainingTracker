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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * Behavioral Compose UI layout-stability, fixed-height above-wellness `ActiveMeasurementInfoSlot`,
 * locked Posture & Duration continuity, `360.dp @ 1.0x/1.3x` stress-locale text-fit, and
 * nominal-vs-warning Light/Dark EN/DE/PL screenshot tests for `ATT-10165` & `ATT-10325`
 * (`REQ-PER-032.1`, `REQ-PER-032.2`, `REQ-PER-032.6`, `TST-PER-040.1`, `TST-PER-040.6`).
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

    private fun activeSlotScenarios(): List<Pair<String, MorningHrvUiState>> = listOf(
        "STABILIZING" to baseActiveWellnessState(MorningHrvPhase.STABILIZING),
        "MEASURING_nominal" to baseActiveWellnessState(MorningHrvPhase.MEASURING),
        "MEASURING_optical" to baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            isOpticalPpiSession = true
        ),
        "MEASURING_highArtifact_strap" to baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            highArtifactWarning = true,
            artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT
        ),
        "MEASURING_highArtifact_optical" to baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            highArtifactWarning = true,
            artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT,
            isOpticalPpiSession = true
        ),
        "MEASURING_rrDropout" to baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            isRrStreamAvailable = false
        ),
        "MEASURING_error" to baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            isRrStreamAvailable = false,
            isHrSensorAvailable = false,
            errorMessageResId = R.string.morning_hrv_error_no_rr
        ),
        "EXTENDING" to baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
        )
    )

    private fun assertDeltaWithinTolerance(label: String, baselineDp: Float, currentDp: Float) {
        val delta = abs(currentDp - baselineDp)
        assertTrue(
            "$label shifted by $delta dp (baseline=$baselineDp, current=$currentDp, max=$MAX_LAYOUT_SHIFT_DP dp)",
            delta <= MAX_LAYOUT_SHIFT_DP
        )
    }

    private fun assertInfoSlotAboveWellness(label: String): Pair<DpRect, DpRect> {
        val slotBounds = composeTestRule.onNodeWithTag("morning_hrv_active_info_slot")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "[$label] Active info slot bottom (${slotBounds.bottom}) must sit above wellness card top (${wellnessBounds.top})",
            slotBounds.bottom <= wellnessBounds.top
        )
        return slotBounds to wellnessBounds
    }

    private fun assertMultiLineBodyFitsInsideSlot(label: String, slotBounds: DpRect) {
        val bodyInteraction = composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_body")
            .assertIsDisplayed()
        val bodyBounds = bodyInteraction.getUnclippedBoundsInRoot()
        assertTrue(
            "[$label] Body bottom (${bodyBounds.bottom}) clipped outside fixed slot bottom (${slotBounds.bottom})",
            bodyBounds.bottom <= slotBounds.bottom + 1.dp
        )

        val semanticsNode = bodyInteraction.fetchSemanticsNode()
        val action = semanticsNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertNotNull("[$label] Missing GetTextLayoutResult on body text", action)
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue("[$label] Failed to compute TextLayoutResult", action!!.invoke(layouts) && layouts.isNotEmpty())
        val layout = layouts.first()
        val text = layout.layoutInput.text.text

        assertFalse("[$label] Body text '$text' overflowed vertically", layout.didOverflowHeight)
        assertFalse("[$label] Body text '$text' overflowed horizontally", layout.didOverflowWidth)
        for (line in 0 until layout.lineCount) {
            assertFalse("[$label] Body text '$text' ellipsized on line $line", layout.isLineEllipsized(line))
        }
        assertEquals(
            "[$label] All characters of body text '$text' must be visible",
            text.length,
            layout.getLineEnd(layout.lineCount - 1, visibleEnd = true)
        )
        // Guard against mid-word wrapping / single-character orphan breaks (Rule 8.5 Point 3)
        for (line in 0 until layout.lineCount - 1) {
            val breakIdx = layout.getLineEnd(line)
            if (breakIdx in 1 until text.length) {
                val before = text[breakIdx - 1]
                val after = text[breakIdx]
                assertFalse(
                    "[$label] Mid-word line break between '$before' and '$after' in '$text' at line $line",
                    before.isLetterOrDigit() && after.isLetterOrDigit()
                )
            }
        }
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

        val (baselineSlotBounds, baselineWellnessBounds) = assertInfoSlotAboveWellness("baseline STABILIZING")
        val baselineWellnessTop = baselineWellnessBounds.top.value
        val baselineSlotHeight = baselineSlotBounds.height.value
        val baselineBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot().height.value

        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_title")
            .assertTextContains(context.getString(R.string.morning_hrv_active_slot_stabilizing_title), substring = false)

        for ((label, scenarioState) in activeSlotScenarios()) {
            uiState = scenarioState
            composeTestRule.waitForIdle()

            val (slotBounds, wellnessBounds) = assertInfoSlotAboveWellness(label)
            val barHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                .getUnclippedBoundsInRoot().height.value
            assertDeltaWithinTolerance("$label wellness.top", baselineWellnessTop, wellnessBounds.top.value)
            assertDeltaWithinTolerance("$label infoSlot.height", baselineSlotHeight, slotBounds.height.value)
            assertDeltaWithinTolerance("$label pinnedBar.height", baselineBarHeight, barHeight)
            assertMultiLineBodyFitsInsideSlot(label, slotBounds)
        }

        // Verify semantic content swaps cleanly for high-artifact, dropout, error, and EXTENDING
        uiState = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            highArtifactWarning = true,
            artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_title")
            .assertTextContains(context.getString(R.string.morning_hrv_artifact_warning_title), substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_body")
            .assertTextContains(
                context.getString(R.string.morning_hrv_active_slot_strap_artifact_body, SAMPLE_HIGH_ARTIFACT_PCT),
                substring = false
            )
        composeTestRule.onNodeWithTag("morning_hrv_pinned_phase_badge")
            .assertTextContains(context.getString(R.string.morning_hrv_pinned_phase_high_artifacts), substring = false)

        uiState = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            isRrStreamAvailable = false,
            errorMessageResId = R.string.morning_hrv_error_no_rr
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_title")
            .assertTextContains(context.getString(R.string.morning_hrv_active_slot_error_title), substring = false)
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_body")
            .assertTextContains(context.getString(R.string.morning_hrv_error_no_rr), substring = false)

        uiState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_title")
            .assertTextContains(context.getString(R.string.morning_hrv_active_slot_extending_title), substring = false)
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
        val postureBounds = composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_locked_icon").assertIsDisplayed()
        val (slotBounds, wellnessBounds) = assertInfoSlotAboveWellness("MEASURING locked")
        assertTrue(
            "Posture card bottom (${postureBounds.bottom}) must sit above active info slot top (${slotBounds.top})",
            postureBounds.bottom <= slotBounds.top
        )
        assertDeltaWithinTolerance("Auto-collapsed MEASURING vs collapsed STABILIZING", collapsedTop, wellnessBounds.top.value)

        // Tap locked card in MEASURING -> stays collapsed
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_expanded").assertDoesNotExist()

        // EXTENDING keeps locked card and fixed info slot at identical positions
        uiState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_locked_icon").assertIsDisplayed()
        val (_, extendingWellnessBounds) = assertInfoSlotAboveWellness("EXTENDING locked")
        assertDeltaWithinTolerance("EXTENDING locked vs collapsed STABILIZING", collapsedTop, extendingWellnessBounds.top.value)
    }

    @Test
    @Tst("TST-PER-040.1")
    fun testActiveInfoSlot_rendersAboveWellnessWithoutBelowFoldDuplicates_andAutoSavedBannerShiftFree_TST_PER_040_1() {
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

        val (_, wellnessBoundsBefore) = assertInfoSlotAboveWellness("active all flags")

        // No duplicated below-the-fold active warning banners exist in pinned active mode
        composeTestRule.onNodeWithTag("morning_hrv_error_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_rr_dropout_guidance").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_artifact_warning_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_optical_guidance_card").assertDoesNotExist()

        // Clearing WellnessAutoSavedBanner on first user edit must not shift MorningWellnessInputCard
        uiState = uiState.copy(wellnessAutoSavedNoticeResId = null)
        composeTestRule.waitForIdle()
        val (_, wellnessBoundsAfterClear) = assertInfoSlotAboveWellness("after clearing auto-saved banner")
        assertDeltaWithinTolerance(
            "Clearing WellnessAutoSavedBanner",
            wellnessBoundsBefore.top.value,
            wellnessBoundsAfterClear.top.value
        )
    }

    @Test
    @Tst("TST-PER-040.6")
    fun testPinnedLiveBarAndActiveInfoSlot_stressLocales_360dp_fontScale1_0And1_3_TST_PER_040_6() {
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

        val scenarios = activeSlotScenarios()
        for (fontScale in listOf(1.0f, StressLocaleComposeTestHelper.STRESS_FONT_SCALE)) {
            for (localeTag in STRESS_LOCALES_ALL) {
                val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(
                    context,
                    localeTag,
                    fontScale
                )
                // Baseline nominal MEASURING
                composeTestRule.runOnIdle {
                    activeLocale = localeTag
                    activeFontScale = fontScale
                    activeState = baseActiveWellnessState(MorningHrvPhase.MEASURING)
                }
                composeTestRule.waitForIdle()
                val (baseSlotBounds, baseWellnessBounds) = assertInfoSlotAboveWellness("$localeTag@${fontScale}x/base")
                val baseBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                    .getUnclippedBoundsInRoot().height.value

                for ((scenarioName, scenarioState) in scenarios) {
                    composeTestRule.runOnIdle { activeState = scenarioState }
                    composeTestRule.waitForIdle()

                    val tag = "$localeTag@${fontScale}x/$scenarioName"
                    val (slotBounds, wellnessBounds) = assertInfoSlotAboveWellness(tag)
                    val barHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                        .getUnclippedBoundsInRoot().height.value

                    assertDeltaWithinTolerance("$tag wellness.top", baseWellnessBounds.top.value, wellnessBounds.top.value)
                    assertDeltaWithinTolerance("$tag infoSlot.height", baseSlotBounds.height.value, slotBounds.height.value)
                    assertDeltaWithinTolerance("$tag pinnedBar.height", baseBarHeight, barHeight)

                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_title").assertIsDisplayed(),
                        label = "$tag/slotTitle",
                        containerBounds = slotBounds
                    )
                    assertMultiLineBodyFitsInsideSlot("$tag/slotBody", slotBounds)
                }

                // Verify PinnedLiveHrvBar single-line buttons/pills in EXTENDING
                val cancelText = localizedContext.getString(R.string.morning_hrv_btn_cancel)
                val extendingPill = localizedContext.getString(R.string.morning_hrv_pinned_phase_extending)
                val finishNowText = localizedContext.getString(R.string.morning_hrv_btn_finish_now)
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
    fun testCaptureNominalVsWarningSlotEnLightDarkScreenshot_ATT_10325() {
        val nominalMeasuringState = baseActiveWellnessState(MorningHrvPhase.MEASURING)
        val highArtifactState = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            highArtifactWarning = true,
            artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10325_nominal_vs_warning_en",
                panelHeight = SCREENSHOT_PANEL_HEIGHT_DP.dp,
                lightState = nominalMeasuringState,
                darkState = highArtifactState
            )
        }
        val bmp = composeTestRule.onNodeWithTag("att10325_nominal_vs_warning_en")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10325/screenshots/01_robolectric_nominal_vs_warning_en.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-PER-040.6")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureNominalVsWarningSlotDeLightDarkScreenshot_ATT_10325() {
        val nominalStabilizingState = baseActiveWellnessState(MorningHrvPhase.STABILIZING)
        val dropoutState = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            isRrStreamAvailable = false
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10325_nominal_vs_warning_de",
                panelHeight = SCREENSHOT_PANEL_HEIGHT_DP.dp,
                lightState = nominalStabilizingState,
                darkState = dropoutState
            )
        }
        val bmp = composeTestRule.onNodeWithTag("att10325_nominal_vs_warning_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10325/screenshots/02_robolectric_nominal_vs_warning_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-PER-040.6")
    @Config(sdk = [34], qualifiers = "pl-rPL-w900dp-h900dp-xhdpi")
    fun testCaptureNominalVsWarningSlotPlStressScreenshot_ATT_10325() {
        val opticalHighArtifactState = baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
            highArtifactWarning = true,
            artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT,
            isOpticalPpiSession = true
        )
        val extendingState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
            extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
            estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
            artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
        )
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SCREENSHOT_PANEL_HEIGHT_DP.dp)
                        .testTag("att10325_pl_stress_1_3x")
                ) {
                    Box(modifier = Modifier.width(StressLocaleComposeTestHelper.COMPACT_WIDTH_DP)) {
                        ATrainingTrackerTheme(darkTheme = false) {
                            MorningHrvCheckContent(uiState = opticalHighArtifactState, onNavigateBack = {})
                        }
                    }
                    Box(modifier = Modifier.width(StressLocaleComposeTestHelper.COMPACT_WIDTH_DP)) {
                        ATrainingTrackerTheme(darkTheme = true) {
                            MorningHrvCheckContent(uiState = extendingState, onNavigateBack = {})
                        }
                    }
                }
            }
        }
        val bmp = composeTestRule.onNodeWithTag("att10325_pl_stress_1_3x")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10325/screenshots/03_robolectric_pl_stress_1_3x.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }
}
