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
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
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
        "READY_noSensor" to baseActiveWellnessState(MorningHrvPhase.READY).copy(
            currentHeartRateBpm = null,
            isHrSensorAvailable = false,
            isRrStreamAvailable = false
        ),
        "READY_hrNoRr" to baseActiveWellnessState(MorningHrvPhase.READY).copy(
            isHrSensorAvailable = true,
            isRrStreamAvailable = false
        ),
        "READY_rrReady" to baseActiveWellnessState(MorningHrvPhase.READY).copy(
            isHrSensorAvailable = true,
            isRrStreamAvailable = true
        ),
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

    private fun sampleCompletedState(
        status: ReadinessStatus = ReadinessStatus.OPTIMAL,
        isSaved: Boolean = true,
        isAutoSaved: Boolean = true,
        highArtifactWarning: Boolean = false,
        signalQualityStatus: HrvSignalQualityStatus = HrvSignalQualityStatus.VALID,
        protocolHintDismissed: Boolean = false,
        selectedContextTags: Set<String> = emptySet()
    ): MorningHrvUiState {
        val entry = HrvReadinessEntry(
            id = if (isSaved) 42L else 0L,
            timestampMs = 1_732_080_000_000L,
            dateIso = "2026-12-10",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 48,
            rmssdMs = 64.2,
            lnRmssd = 4.16,
            hrvScore100 = 83.2,
            sdnnMs = 76.0,
            artifactRatePct = if (highArtifactWarning) SAMPLE_HIGH_ARTIFACT_PCT else 1.1,
            durationSec = MorningHrvCheckViewModel.DURATION_STANDARD_SEC,
            posture = HrvPosture.SUPINE
        )
        val readiness = HrvReadinessResult(
            targetDateIso = entry.dateIso,
            posture = entry.posture,
            status = status,
            mu7d = 4.12,
            n7d = 7,
            mu60d = 4.08,
            sigma60d = 0.15,
            n60d = 42,
            swcLower = 4.005,
            swcUpper = 4.155,
            calibrationDaysCount = 42,
            calibrationProgressMessage = "Calibration complete",
            todayEntry = entry
        )
        return baseActiveWellnessState(MorningHrvPhase.COMPLETED).copy(
            currentHeartRateBpm = 48,
            artifactRatePct = entry.artifactRatePct,
            highArtifactWarning = highArtifactWarning,
            signalQualityStatus = signalQualityStatus,
            computedEntry = entry,
            readinessResult = readiness,
            savedEntryId = if (isSaved) 42L else null,
            isSaved = isSaved,
            isAutoSaved = isAutoSaved,
            protocolHintDismissed = protocolHintDismissed,
            selectedContextTags = selectedContextTags
        )
    }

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

                // Verify PinnedLiveHrvBar single-line buttons/pills in READY, EXTENDING & COMPLETED
                composeTestRule.runOnIdle {
                    activeState = baseActiveWellnessState(MorningHrvPhase.READY).copy(
                        isHrSensorAvailable = true,
                        isRrStreamAvailable = false
                    )
                }
                composeTestRule.waitForIdle()
                val waitingRrPill = localizedContext.getString(R.string.morning_hrv_pinned_phase_waiting_rr)
                val startBtnText = localizedContext.getString(R.string.morning_hrv_pinned_btn_start)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(waitingRrPill).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/readyWaitingRrPill",
                    expectedText = waitingRrPill
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(startBtnText).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/readyStartBtn",
                    expectedText = startBtnText
                )

                composeTestRule.runOnIdle {
                    activeState = baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
                        extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
                        estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
                        artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
                    )
                }
                composeTestRule.waitForIdle()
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

                // COMPLETED auto-saved (Optimal + Discard + Done + Auto-saved)
                composeTestRule.runOnIdle {
                    activeState = sampleCompletedState(status = ReadinessStatus.OPTIMAL, isSaved = true, isAutoSaved = true)
                }
                composeTestRule.waitForIdle()
                val completedSavedBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                    .getUnclippedBoundsInRoot().height.value
                assertDeltaWithinTolerance(
                    "$localeTag@${fontScale}x/completedSavedBarHeight",
                    baseBarHeight,
                    completedSavedBarHeight
                )
                val discardText = localizedContext.getString(R.string.morning_hrv_btn_discard)
                val doneText = localizedContext.getString(R.string.morning_hrv_pinned_btn_done)
                val optimalPill = localizedContext.getString(R.string.morning_hrv_pinned_status_optimal)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(optimalPill).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/completedOptimalPill",
                    expectedText = optimalPill
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(discardText).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/completedDiscard",
                    expectedText = discardText
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithTag("morning_hrv_pinned_done_button").assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/completedPinnedDone",
                    expectedText = doneText
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithTag("morning_hrv_result_done_button")
                        .performScrollTo()
                        .assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/completedResultDone",
                    expectedText = doneText
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button")
                        .performScrollTo()
                        .assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/completedWellnessDone",
                    expectedText = doneText
                )

                // COMPLETED poor-quality unsaved (Calibrating + Discard + Save)
                composeTestRule.runOnIdle {
                    activeState = sampleCompletedState(
                        status = ReadinessStatus.CALIBRATING,
                        isSaved = false,
                        isAutoSaved = false,
                        highArtifactWarning = true,
                        signalQualityStatus = HrvSignalQualityStatus.HIGH_ARTIFACTS
                    )
                }
                composeTestRule.waitForIdle()
                val completedUnsavedBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                    .getUnclippedBoundsInRoot().height.value
                assertDeltaWithinTolerance(
                    "$localeTag@${fontScale}x/completedUnsavedBarHeight",
                    baseBarHeight,
                    completedUnsavedBarHeight
                )
                val calibratingPill = localizedContext.getString(R.string.morning_hrv_pinned_status_calibrating)
                val saveText = localizedContext.getString(R.string.morning_hrv_btn_save)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(calibratingPill).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/completedCalibratingPill",
                    expectedText = calibratingPill
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(saveText).assertIsDisplayed(),
                    label = "$localeTag@${fontScale}x/completedSave",
                    expectedText = saveText
                )
            }
        }
    }

    @Test
    @Tst("TST-PER-040.1")
    fun testScrolledDownFullLifecycle_preservesScrollViewportPositionAndTextFocus_TST_PER_040_1() {
        verifyScrolledDownLifecyclePreservation(protocolDismissed = false)
    }

    @Test
    @Tst("TST-PER-040.1")
    fun testScrolledDownFullLifecycleWithDismissedProtocolHint_preservesScrollAndFocus_TST_PER_040_1() {
        verifyScrolledDownLifecyclePreservation(protocolDismissed = true)
    }

    private fun verifyScrolledDownLifecyclePreservation(protocolDismissed: Boolean) {
        val sickTags = setOf("Sick")
        var uiState by mutableStateOf(
            baseActiveWellnessState(MorningHrvPhase.READY).copy(
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags,
                isHrSensorAvailable = true,
                isRrStreamAvailable = false
            )
        )
        var doneClicks = 0

        composeTestRule.setContent {
            key(protocolDismissed) {
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(
                        uiState = uiState,
                        onNavigateBack = { doneClicks++ }
                    )
                }
            }
        }

        // Scroll down to lower wellness Sick note field and focus it
        composeTestRule.onNodeWithTag("morning_hrv_sick_note_field")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_sick_note_field").assertIsFocused()

        val baselineNoteTop = composeTestRule.onNodeWithTag("morning_hrv_sick_note_field")
            .getUnclippedBoundsInRoot().top.value
        val baselineSaveBtnTop = composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .getUnclippedBoundsInRoot().top.value
        val baselineBarHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .getUnclippedBoundsInRoot().height.value

        val transitions = listOf(
            "READY_rrReady" to baseActiveWellnessState(MorningHrvPhase.READY).copy(
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags,
                isHrSensorAvailable = true,
                isRrStreamAvailable = true
            ),
            "STABILIZING_autoStart" to baseActiveWellnessState(MorningHrvPhase.STABILIZING).copy(
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags
            ),
            "MEASURING" to baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags
            ),
            "MEASURING_highArtifact" to baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags,
                highArtifactWarning = true,
                artifactRatePct = SAMPLE_HIGH_ARTIFACT_PCT
            ),
            "EXTENDING" to baseActiveWellnessState(MorningHrvPhase.EXTENDING).copy(
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags,
                extensionElapsedSec = SAMPLE_EXT_ELAPSED_SEC,
                estimatedExtensionRemainingSec = SAMPLE_EXT_ETA_SEC,
                artifactRatePct = SAMPLE_EXT_ARTIFACT_PCT
            ),
            "COMPLETED_autoSaved" to sampleCompletedState(
                status = ReadinessStatus.OPTIMAL,
                isSaved = true,
                isAutoSaved = true,
                highArtifactWarning = false,
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags
            ),
            "COMPLETED_poorQuality" to sampleCompletedState(
                status = ReadinessStatus.FATIGUED_LOW,
                isSaved = false,
                isAutoSaved = false,
                highArtifactWarning = true,
                signalQualityStatus = HrvSignalQualityStatus.SMOOTHED_STREAM,
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags
            ),
            "READY_afterDiscard" to baseActiveWellnessState(MorningHrvPhase.READY).copy(
                protocolHintDismissed = protocolDismissed,
                selectedContextTags = sickTags
            )
        )

        for ((label, nextState) in transitions) {
            uiState = nextState
            composeTestRule.waitForIdle()

            val tag = "dismissed=$protocolDismissed/$label"
            val noteTop = composeTestRule.onNodeWithTag("morning_hrv_sick_note_field")
                .assertIsDisplayed()
                .assertIsFocused()
                .getUnclippedBoundsInRoot().top.value
            val saveBtnTop = composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
                .getUnclippedBoundsInRoot().top.value
            val barHeight = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot().height.value

            assertDeltaWithinTolerance("$tag noteField.top", baselineNoteTop, noteTop)
            assertDeltaWithinTolerance("$tag saveBtn.top", baselineSaveBtnTop, saveBtnTop)
            assertDeltaWithinTolerance("$tag pinnedBar.height", baselineBarHeight, barHeight)
        }

        // Transition back to COMPLETED while scrolled down, verify pinned Done works, then scroll up to reveal full card
        uiState = sampleCompletedState(
            status = ReadinessStatus.OPTIMAL,
            isSaved = true,
            isAutoSaved = true,
            highArtifactWarning = true,
            protocolHintDismissed = protocolDismissed,
            selectedContextTags = sickTags
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_rmssd").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_done_button").assertIsDisplayed().performClick()
        assertEquals(1, doneClicks)
        composeTestRule.onNodeWithTag("morning_hrv_result_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_artifact_warning_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Tst("TST-PER-040.1")
    fun testUnscrolledTransitionToCompleted_naturallyRevealsExpandedReadinessResultCardAtTop_TST_PER_040_1() {
        var uiState by mutableStateOf(baseActiveWellnessState(MorningHrvPhase.MEASURING))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
            }
        }

        // User stays unscrolled at top (scrollState == 0)
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot").assertIsDisplayed()

        // Transition to COMPLETED -> expanded ReadinessResultCard is immediately visible at top
        uiState = sampleCompletedState(status = ReadinessStatus.OPTIMAL, isSaved = true, isAutoSaved = true)
        composeTestRule.waitForIdle()

        val pinnedBarBounds = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val resultBounds = composeTestRule.onNodeWithTag("morning_hrv_result_card")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithTag("morning_hrv_saved_indicator").assertIsDisplayed()
        assertTrue(
            "Pinned bar (${pinnedBarBounds.bottom}) must sit above expanded ReadinessResultCard (${resultBounds.top})",
            pinnedBarBounds.bottom <= resultBounds.top
        )
        assertTrue(
            "Unscrolled ReadinessResultCard (${resultBounds.top}) must appear naturally near top of viewport",
            resultBounds.top < 360.dp
        )
    }

    @Test
    @Tst("TST-PER-040.1")
    fun testPureWellnessAndHrvOnlyModes_remainUnchangedByUnifiedPinnedScaffold_TST_PER_040_1() {
        var uiState by mutableStateOf(
            MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
            }
        }

        // Pure Wellness Mode untouched
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button").assertIsDisplayed()

        // HRV-only Mode untouched across READY -> MEASURING -> COMPLETED
        uiState = MorningHrvUiState(
            phase = MorningHrvPhase.READY,
            enableMorningSleepAndWellness = false,
            currentHeartRateBpm = SAMPLE_HR_BPM
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").assertIsDisplayed()

        uiState = sampleCompletedState().copy(enableMorningSleepAndWellness = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_result_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_discard_button").assertIsDisplayed()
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

    @Test
    @Tst("TST-PER-040.6")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureUnifiedReadyAndActiveDeLightDarkScreenshot_ATT_10349() {
        val readyState = baseActiveWellnessState(MorningHrvPhase.READY)
        val measuringState = baseActiveWellnessState(MorningHrvPhase.MEASURING)
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att10349_ready_and_active_de",
                panelHeight = SCREENSHOT_PANEL_HEIGHT_DP.dp,
                lightState = readyState,
                darkState = measuringState
            )
        }
        val bmp = composeTestRule.onNodeWithTag("att10349_ready_and_active_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10349/screenshots/01_robolectric_ready_and_active_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-PER-040.6")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h900dp-xhdpi")
    fun testCaptureCompletedUnscrolledVsScrolledDeLightDarkScreenshot_ATT_10349() {
        val unscrolledCompleted = sampleCompletedState(status = ReadinessStatus.OPTIMAL, isSaved = true, isAutoSaved = true)
        var scrolledState by mutableStateOf(
            baseActiveWellnessState(MorningHrvPhase.MEASURING).copy(selectedContextTags = setOf("Sick"))
        )
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(840.dp)
                    .height(SCREENSHOT_PANEL_HEIGHT_DP.dp)
                    .testTag("att10349_completed_unscrolled_vs_scrolled_de")
            ) {
                Box(modifier = Modifier.weight(1f).height(SCREENSHOT_PANEL_HEIGHT_DP.dp)) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        MorningHrvCheckContent(uiState = unscrolledCompleted, onNavigateBack = {})
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(SCREENSHOT_PANEL_HEIGHT_DP.dp)
                        .testTag("att10349_right_scrolled_panel")
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        MorningHrvCheckContent(uiState = scrolledState, onNavigateBack = {})
                    }
                }
            }
        }
        // Scroll right panel down to Sick note field, then transition to COMPLETED -> wellness stays anchored!
        composeTestRule.onNodeWithTag("morning_hrv_sick_note_field").performScrollTo().assertIsDisplayed()
        scrolledState = sampleCompletedState(
            status = ReadinessStatus.OPTIMAL,
            isSaved = true,
            isAutoSaved = true,
            selectedContextTags = setOf("Sick")
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_sick_note_field").assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("att10349_completed_unscrolled_vs_scrolled_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10349/screenshots/02_robolectric_completed_unscrolled_vs_scrolled_de.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-PER-040.6")
    @Config(sdk = [34], qualifiers = "pl-rPL-w900dp-h900dp-xhdpi")
    fun testCaptureReadyAndCompletedStress1_3xDePlScreenshot_ATT_10349() {
        val deReadyNoRr = baseActiveWellnessState(MorningHrvPhase.READY).copy(
            isHrSensorAvailable = true,
            isRrStreamAvailable = false
        )
        val plCompletedUnsaved = sampleCompletedState(
            status = ReadinessStatus.CALIBRATING,
            isSaved = false,
            isAutoSaved = false,
            highArtifactWarning = true,
            signalQualityStatus = HrvSignalQualityStatus.HIGH_ARTIFACTS
        )
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            val deContext = StressLocaleComposeTestHelper.createLocalizedContext(
                context,
                "de",
                StressLocaleComposeTestHelper.STRESS_FONT_SCALE
            )
            val plContext = StressLocaleComposeTestHelper.createLocalizedContext(
                context,
                "pl",
                StressLocaleComposeTestHelper.STRESS_FONT_SCALE
            )
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE
                )
            ) {
                Row(
                    modifier = Modifier
                        .width(728.dp)
                        .height(SCREENSHOT_PANEL_HEIGHT_DP.dp)
                        .testTag("att10349_stress_1_3x_de_pl"),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
                ) {
                    CompositionLocalProvider(
                        LocalContext provides deContext,
                        LocalConfiguration provides deContext.resources.configuration
                    ) {
                        Box(modifier = Modifier.width(StressLocaleComposeTestHelper.COMPACT_WIDTH_DP)) {
                            ATrainingTrackerTheme(darkTheme = false) {
                                MorningHrvCheckContent(uiState = deReadyNoRr, onNavigateBack = {})
                            }
                        }
                    }
                    CompositionLocalProvider(
                        LocalContext provides plContext,
                        LocalConfiguration provides plContext.resources.configuration
                    ) {
                        Box(modifier = Modifier.width(StressLocaleComposeTestHelper.COMPACT_WIDTH_DP)) {
                            ATrainingTrackerTheme(darkTheme = true) {
                                MorningHrvCheckContent(uiState = plCompletedUnsaved, onNavigateBack = {})
                            }
                        }
                    }
                }
            }
        }
        val bmp = composeTestRule.onNodeWithTag("att10349_stress_1_3x_de_pl")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10349/screenshots/03_robolectric_stress_1_3x_de_pl.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-PER-040.5")
    fun testPinnedDoneButton_dispatchesDedicatedOnDoneCallbackDistinctFromTopBarBack_TST_PER_040_5() {
        var backClicks = 0
        var doneClicks = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = sampleCompletedState(
                        status = ReadinessStatus.OPTIMAL,
                        isSaved = true,
                        isAutoSaved = true
                    ),
                    onNavigateBack = { backClicks++ },
                    onDone = { doneClicks++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_pinned_done_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, doneClicks)
        assertEquals(0, backClicks)
    }
}
