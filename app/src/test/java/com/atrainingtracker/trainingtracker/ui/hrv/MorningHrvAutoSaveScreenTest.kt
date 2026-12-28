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
import androidx.compose.ui.test.assertIsEnabled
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
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SAMPLE_ENTRY_ID = 42L
private const val SAMPLE_EPOCH_MS = 1_732_080_000_000L
private const val CLEAN_HR_BPM = 48
private const val POOR_HR_BPM = 56
private const val CLEAN_RMSSD = 64.2
private const val CLEAN_LN_RMSSD = 4.16
private const val CLEAN_SCORE = 83.2
private const val CLEAN_SDNN = 76.0
private const val CLEAN_ARTIFACT_PCT = 1.1
private const val POOR_ARTIFACT_PCT = 8.4
private const val SAMPLE_DURATION_SEC = 60
private const val SAMPLE_MU_7D = 4.12
private const val SAMPLE_N_7D = 7
private const val SAMPLE_MU_60D = 4.08
private const val SAMPLE_SIGMA_60D = 0.15
private const val SAMPLE_N_60D = 42
private const val SAMPLE_SWC_LOWER = 4.005
private const val SAMPLE_SWC_UPPER = 4.155
private const val PANEL_HEIGHT_DP = 960
private const val BELOW_FOLD_PANEL_HEIGHT_DP = 1650

/**
 * Compose UI & stress-locale tests for ATT-9833 decoupled completed HRV result layout,
 * auto-saved confirmation indicator, poor-quality discard/save prominence, and decoupled
 * Morning Wellness saving (`REQ-PER-032.5`, `REQ-HRV-041`, `REQ-TRK-068.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w900dp-h1000dp-xhdpi")
class MorningHrvAutoSaveScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2826.1")
    fun testCompletedCleanAutoSaved_placesSavedIndicatorAndDiscardAboveWellness_TST_PER_040_5() {
        var discardClicks = 0
        var saveWellnessClicks = 0
        val uiState = cleanAutoSavedUiState()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = uiState,
                    onNavigateBack = {},
                    onDiscard = { discardClicks++ },
                    onSaveStandaloneWellness = { saveWellnessClicks++ }
                )
            }
        }

        val discardBounds = composeTestRule.onNodeWithTag("morning_hrv_discard_button").getUnclippedBoundsInRoot()
        val resultBounds = composeTestRule.onNodeWithTag("morning_hrv_result_card").getUnclippedBoundsInRoot()
        val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card").getUnclippedBoundsInRoot()
        val saveWellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .getUnclippedBoundsInRoot()

        assertTrue(discardBounds.bottom <= resultBounds.top)
        assertTrue(resultBounds.bottom <= wellnessBounds.top)
        assertTrue(wellnessBounds.bottom <= saveWellnessBounds.top)

        composeTestRule.onNodeWithTag("morning_hrv_saved_indicator").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_auto_saved_indicator))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_done_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_save_button").assertDoesNotExist()

        composeTestRule.onNodeWithTag("morning_hrv_discard_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, discardClicks)
        assertEquals(1, saveWellnessClicks)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCompletedPoorQuality_showsWarningAndDiscardSaveAboveWellness_TST_TRK_068_3() {
        var discardClicks = 0
        var saveClicks = 0
        val uiState = poorQualityUnsavedUiState()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = uiState,
                    onNavigateBack = {},
                    onDiscard = { discardClicks++ },
                    onSave = { saveClicks++ }
                )
            }
        }

        val discardBounds = composeTestRule.onNodeWithTag("morning_hrv_discard_button").getUnclippedBoundsInRoot()
        val saveBounds = composeTestRule.onNodeWithTag("morning_hrv_save_button").getUnclippedBoundsInRoot()
        val resultBounds = composeTestRule.onNodeWithTag("morning_hrv_result_card").getUnclippedBoundsInRoot()
        val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card").getUnclippedBoundsInRoot()

        assertTrue(discardBounds.bottom <= resultBounds.top)
        assertTrue(saveBounds.bottom <= resultBounds.top)
        assertTrue(resultBounds.bottom <= wellnessBounds.top)

        composeTestRule.onNodeWithTag("morning_hrv_smoothed_warning_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_saved_indicator").assertDoesNotExist()

        composeTestRule.onNodeWithTag("morning_hrv_discard_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("morning_hrv_save_button")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, discardClicks)
        assertEquals(1, saveClicks)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCompletedManualSave_showsSavedNotAutoSavedBanner_TST_PER_040_5() {
        val manualSavedState = poorQualityUnsavedUiState().copy(
            savedEntryId = SAMPLE_ENTRY_ID,
            isSaved = true,
            isAutoSaved = false
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = manualSavedState, onNavigateBack = {})
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_saved_indicator").performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(
            hasText(context.getString(R.string.morning_hrv_btn_saved)) and
                hasAnyAncestor(hasTestTag("morning_hrv_saved_indicator"))
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_auto_saved_indicator))
            .assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCompletedAutoSavedControls_stressLocales_360dp_fontScale1_3_TST_HRV_041() {
        val uiState = cleanAutoSavedUiState()
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
                }
            },
            verify = { localeTag, localizedContext ->
                val indicatorText = localizedContext.getString(R.string.morning_hrv_auto_saved_indicator)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(indicatorText).performScrollTo().assertIsDisplayed(),
                    label = "$localeTag/autoSavedIndicator",
                    expectedText = indicatorText
                )
                val discardText = localizedContext.getString(R.string.morning_hrv_btn_discard)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(discardText).assertIsDisplayed(),
                    label = "$localeTag/discardButton",
                    expectedText = discardText
                )
                val wellnessSaveText = localizedContext.getString(R.string.morning_hrv_btn_save_wellness)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(wellnessSaveText).performScrollTo().assertIsDisplayed(),
                    label = "$localeTag/saveWellnessButton",
                    expectedText = wellnessSaveText
                )
            }
        )
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCompletedPoorQualitySideBySideButtons_stressLocales_360dp_fontScale1_3_TST_TRK_068_3() {
        val uiState = poorQualityUnsavedUiState()
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
                }
            },
            verify = { localeTag, localizedContext ->
                val discardText = localizedContext.getString(R.string.morning_hrv_btn_discard)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(discardText).assertIsDisplayed(),
                    label = "$localeTag/poorQualityDiscardButton",
                    expectedText = discardText
                )
                val saveText = localizedContext.getString(R.string.morning_hrv_btn_save)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithText(saveText).assertIsDisplayed(),
                    label = "$localeTag/poorQualitySaveButton",
                    expectedText = saveText
                )
            }
        )
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCaptureCompletedAutoSavedAndPoorQualityLightDarkScreenshot_ATT_9833() {
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att9833_completed_states_light_dark",
                panelHeight = PANEL_HEIGHT_DP.dp,
                lightState = cleanAutoSavedUiState(),
                darkState = poorQualityUnsavedUiState()
            )
        }

        val bmp = composeTestRule.onNodeWithTag("att9833_completed_states_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9833_completed_states_light_dark.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-2826.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h1800dp-xhdpi")
    fun testCaptureCompletedGermanBelowFoldWellnessScreenshot_ATT_9833() {
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att9833_completed_de_below_fold",
                panelHeight = BELOW_FOLD_PANEL_HEIGHT_DP.dp,
                lightState = cleanAutoSavedUiState(includeAllWellness = true),
                darkState = poorQualityUnsavedUiState(includeAllWellness = true)
            )
        }

        val bmp = composeTestRule.onNodeWithTag("att9833_completed_de_below_fold")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9833_completed_de_below_fold.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    private fun cleanAutoSavedUiState(includeAllWellness: Boolean = false): MorningHrvUiState {
        val entry = sampleEntry(id = SAMPLE_ENTRY_ID, artifactRatePct = CLEAN_ARTIFACT_PCT)
        return MorningHrvUiState(
            phase = MorningHrvPhase.COMPLETED,
            currentHeartRateBpm = CLEAN_HR_BPM,
            artifactRatePct = CLEAN_ARTIFACT_PCT,
            signalQualityStatus = HrvSignalQualityStatus.VALID,
            computedEntry = entry,
            readinessResult = sampleReadiness(entry),
            savedEntryId = SAMPLE_ENTRY_ID,
            isSaved = true,
            isAutoSaved = true,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = includeAllWellness,
            enableContextTags = includeAllWellness
        )
    }

    private fun poorQualityUnsavedUiState(includeAllWellness: Boolean = false): MorningHrvUiState {
        val entry = sampleEntry(id = 0L, artifactRatePct = POOR_ARTIFACT_PCT)
        return MorningHrvUiState(
            phase = MorningHrvPhase.COMPLETED,
            currentHeartRateBpm = POOR_HR_BPM,
            artifactRatePct = POOR_ARTIFACT_PCT,
            highArtifactWarning = true,
            signalQualityStatus = HrvSignalQualityStatus.SMOOTHED_STREAM,
            computedEntry = entry,
            readinessResult = sampleReadiness(entry),
            savedEntryId = null,
            isSaved = false,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = includeAllWellness,
            enableContextTags = includeAllWellness
        )
    }

    private fun sampleEntry(id: Long, artifactRatePct: Double) = HrvReadinessEntry(
        id = id,
        timestampMs = SAMPLE_EPOCH_MS,
        dateIso = "2026-11-28",
        timezoneId = "Europe/Berlin",
        restingHrBpm = CLEAN_HR_BPM,
        rmssdMs = CLEAN_RMSSD,
        lnRmssd = CLEAN_LN_RMSSD,
        hrvScore100 = CLEAN_SCORE,
        sdnnMs = CLEAN_SDNN,
        artifactRatePct = artifactRatePct,
        durationSec = SAMPLE_DURATION_SEC,
        posture = HrvPosture.SUPINE
    )

    private fun sampleReadiness(entry: HrvReadinessEntry) = HrvReadinessResult(
        targetDateIso = entry.dateIso,
        posture = entry.posture,
        status = ReadinessStatus.OPTIMAL,
        mu7d = SAMPLE_MU_7D,
        n7d = SAMPLE_N_7D,
        mu60d = SAMPLE_MU_60D,
        sigma60d = SAMPLE_SIGMA_60D,
        n60d = SAMPLE_N_60D,
        swcLower = SAMPLE_SWC_LOWER,
        swcUpper = SAMPLE_SWC_UPPER,
        calibrationDaysCount = SAMPLE_N_60D,
        calibrationProgressMessage = "Calibration complete",
        todayEntry = entry
    )
}
