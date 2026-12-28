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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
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
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvReadinessTrendCard
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvReadinessTrendMath
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Behavioral Compose UI verification & Rule 8.5 Light/Dark PNG capture for Polar Verity Sense
 * optical PPI morning HRV guidance, provenance badges, and trend card segmented modality selector
 * (`REQ-HRV-049.2`, `REQ-HRV-049.4`, `TST-HRV-049.2`, `TST-HRV-049.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w860dp-h1000dp-xhdpi")
class MorningHrvOpticalPpiUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2826.1")
    fun testOpticalPpiMorningHrv_showsGuidanceProvenanceAndOpticalArtifactAdvice_TST_HRV_049() {
        // REQ-HRV-049.2 / TST-HRV-049.2: optical guidance banner, artifact copy, provenance badge
        val uiState = MorningHrvUiTestHelpers.buildSampleOpticalUiState(
            artifactRatePct = HIGH_ARTIFACT_PCT,
            highArtifactWarning = true,
            signalQualityStatus = HrvSignalQualityStatus.HIGH_ARTIFACTS,
            calibrationDaysCount = 1
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = uiState, onNavigateBack = {}, forceFullHrv = true)
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_optical_guidance_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_optical_guidance_title)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_optical_artifact_warning_desc, HIGH_ARTIFACT_PCT)
        ).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_smoothed_warning_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_optical_provenance_badge")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testTrendCard_segmentedModalitySelectorSwitchesBetweenEcgAndOpticalCohorts_TST_HRV_049() {
        // REQ-HRV-049.4 / TST-HRV-049.4: segmented selector toggles ECG vs Optical PPI cohorts
        val base = LocalDate.of(COHORT_YEAR, COHORT_MONTH, 1)
        val entries = MorningHrvUiTestHelpers.buildMixedModalityCohortEntries(base, COHORT_DAYS)
        val dailyLoads = mapOf(base.plusDays(1).toString() to SAMPLE_TRAINING_LOAD)
        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SUPINE,
            dailyTrainingLoads = dailyLoads
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                HrvReadinessTrendCard(
                    series = series,
                    selectedPosture = HrvPosture.SUPINE,
                    onSelectPosture = {},
                    metricMode = HrvTrendMetricMode.LN_RMSSD,
                    onSelectMetricMode = {},
                    showTrainingLoad = true,
                    onToggleTrainingLoad = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("hrv_trend_modality_selector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_optical_badge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()

        composeTestRule.onNodeWithText(context.getString(R.string.hrv_modality_optical_ppi_short)).performClick()
        composeTestRule.onNodeWithTag("hrv_trend_optical_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertDoesNotExist()

        composeTestRule.onNodeWithText(context.getString(R.string.hrv_modality_ecg_short)).performClick()
        composeTestRule.onNodeWithTag("hrv_trend_optical_badge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCaptureOpticalPpiMorningHrvLightDarkPng_TST_HRV_049() {
        val uiState = MorningHrvUiTestHelpers.buildSampleOpticalUiState()
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "optical_ppi_light_dark",
                panelHeight = PREVIEW_PANEL_HEIGHT_DP.dp,
                lightState = uiState,
                darkState = uiState,
                forceFullHrv = true
            )
        }

        val bmp = composeTestRule.onNodeWithTag("optical_ppi_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9177_morning_hrv_optical_ppi.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testOpticalGuidance_hidesSeparateBaselineNoteWhenNoEcgHistoryAndRetainsWhenPresent_TST_HRV_049() {
        // REQ-HRV-049.2 / TST-HRV-049.2 (ATT-10472): OpticalPpiGuidanceCard conditional copy
        var hasEcgHistory by mutableStateOf(false)
        val baseState = MorningHrvUiTestHelpers.buildSampleOpticalUiState()
        val opticalOnlyDesc = context.getString(R.string.morning_hrv_optical_guidance_desc_optical_only)
        val dualModalityDesc = context.getString(R.string.morning_hrv_optical_guidance_desc)
        val title = context.getString(R.string.morning_hrv_optical_guidance_title)

        assertFalse("Optical-only desc must omit baseline mention", opticalOnlyDesc.contains("baseline", ignoreCase = true))
        assertFalse("Optical-only desc must omit ECG mention", opticalOnlyDesc.contains("ECG", ignoreCase = true))
        assertTrue("Dual-modality desc must retain baseline mention", dualModalityDesc.contains("baseline", ignoreCase = true))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = baseState.copy(hasEcgBaselineHistory = hasEcgHistory),
                    onNavigateBack = {},
                    forceFullHrv = true
                )
            }
        }

        // 1. Optical-only user (hasEcgBaselineHistory == false)
        composeTestRule.onNodeWithTag("morning_hrv_optical_guidance_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(title).assertIsDisplayed()
        composeTestRule.onNodeWithText(opticalOnlyDesc).assertIsDisplayed()
        composeTestRule.onNodeWithText(dualModalityDesc).assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_optical_provenance_badge").performScrollTo().assertIsDisplayed()

        // 2. Dual-modality user (hasEcgBaselineHistory == true)
        hasEcgHistory = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_optical_guidance_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(title).assertIsDisplayed()
        composeTestRule.onNodeWithText(dualModalityDesc).assertIsDisplayed()
        composeTestRule.onNodeWithText(opticalOnlyDesc).assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_optical_provenance_badge").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testActiveSlotOpticalGuidance_conditionsBaselineCopyOnEcgHistoryInEnAndDe_TST_HRV_049() {
        // REQ-HRV-049.2 / TST-HRV-049.2 (ATT-10472): ActiveMeasurementInfoSlot EN + Light/Dark PNG capture
        var hasEcgHistory by mutableStateOf(false)
        val opticalOnlyBody = context.getString(R.string.morning_hrv_active_slot_optical_body_optical_only)
        val dualModalityBody = context.getString(R.string.morning_hrv_active_slot_optical_body)
        val title = context.getString(R.string.morning_hrv_optical_guidance_title)

        assertFalse("Optical-only slot body must omit baseline mention", opticalOnlyBody.contains("baseline", ignoreCase = true))
        assertTrue("Dual-modality slot body must retain baseline mention", dualModalityBody.contains("baseline", ignoreCase = true))

        val measuringOpticalState = MorningHrvUiState(
            phase = MorningHrvPhase.MEASURING,
            posture = HrvPosture.SEATED,
            remainingSec = 42,
            currentHeartRateBpm = 54,
            beatCount = 18,
            isOpticalPpiSession = true,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            isHrSensorAvailable = true,
            isRrStreamAvailable = true
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = measuringOpticalState.copy(hasEcgBaselineHistory = hasEcgHistory),
                    onNavigateBack = {}
                )
            }
        }

        // 1. Optical-only active slot
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_title").assertTextEquals(title)
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_body").assertTextEquals(opticalOnlyBody)

        // 2. Dual-modality active slot
        hasEcgHistory = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_title").assertTextEquals(title)
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_body").assertTextEquals(dualModalityBody)
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun testCaptureOpticalGuidanceComparisonEnPng_TST_HRV_049() {
        val measuringOpticalState = MorningHrvUiState(
            phase = MorningHrvPhase.MEASURING,
            posture = HrvPosture.SEATED,
            remainingSec = 42,
            currentHeartRateBpm = 54,
            beatCount = 18,
            isOpticalPpiSession = true,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            isHrSensorAvailable = true,
            isRrStreamAvailable = true
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "att_10472_en_comparison",
                panelHeight = COMPARE_PANEL_HEIGHT_DP.dp,
                lightState = measuringOpticalState.copy(hasEcgBaselineHistory = false),
                darkState = measuringOpticalState.copy(hasEcgBaselineHistory = true),
                forceFullHrv = false
            )
        }
        val bmp = composeTestRule.onNodeWithTag("att_10472_en_comparison")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10472/ATT-10472_en_active_slot_comparison.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-2826.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    fun testCaptureOpticalGuidanceGerman360dpPng_TST_HRV_049() {
        // REQ-HRV-049.2 / Rule 8.5 (ATT-10472): Stress-locale (de) 360dp check for both surfaces & both history states
        val deOpticalOnlyCard = context.getString(R.string.morning_hrv_optical_guidance_desc_optical_only)
        val deDualCard = context.getString(R.string.morning_hrv_optical_guidance_desc)
        val deOpticalOnlySlot = context.getString(R.string.morning_hrv_active_slot_optical_body_optical_only)
        val deDualSlot = context.getString(R.string.morning_hrv_active_slot_optical_body)

        assertFalse("DE optical-only card must omit Baseline", deOpticalOnlyCard.contains("Baseline", ignoreCase = true))
        assertFalse("DE optical-only card must omit EKG", deOpticalOnlyCard.contains("EKG", ignoreCase = true))
        assertFalse("DE optical-only slot must omit Baseline", deOpticalOnlySlot.contains("Baseline", ignoreCase = true))
        assertTrue("DE dual-modality card must retain Baseline", deDualCard.contains("Baseline", ignoreCase = true))
        assertTrue("DE dual-modality slot must retain Baseline", deDualSlot.contains("Baseline", ignoreCase = true))

        val baseMeasuring = MorningHrvUiState(
            phase = MorningHrvPhase.MEASURING,
            posture = HrvPosture.SEATED,
            remainingSec = 42,
            currentHeartRateBpm = 54,
            beatCount = 18,
            isOpticalPpiSession = true,
            isHrSensorAvailable = true,
            isRrStreamAvailable = true
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                val palette = rememberPacingWarningPalette()
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp)
                        .testTag("att_10472_de_360dp"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ActiveMeasurementInfoSlot(
                        uiState = baseMeasuring.copy(hasEcgBaselineHistory = false),
                        palette = palette,
                        modifier = Modifier.testTag("de_slot_optical_only")
                    )
                    OpticalPpiGuidanceCard(
                        hasEcgBaselineHistory = false,
                        modifier = Modifier.testTag("de_card_optical_only")
                    )
                    HorizontalDivider()
                    ActiveMeasurementInfoSlot(
                        uiState = baseMeasuring.copy(hasEcgBaselineHistory = true),
                        palette = palette,
                        modifier = Modifier.testTag("de_slot_dual")
                    )
                    OpticalPpiGuidanceCard(
                        hasEcgBaselineHistory = true,
                        modifier = Modifier.testTag("de_card_dual")
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(deOpticalOnlySlot).assertIsDisplayed()
        composeTestRule.onNodeWithText(deOpticalOnlyCard).assertIsDisplayed()
        composeTestRule.onNodeWithText(deDualSlot).assertIsDisplayed()
        composeTestRule.onNodeWithText(deDualCard).assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("att_10472_de_360dp")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10472/ATT-10472_de_360dp_guidance_states.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    companion object {
        private const val HIGH_ARTIFACT_PCT = 7.4
        private const val COHORT_YEAR = 2026
        private const val COHORT_MONTH = 11
        private const val COHORT_DAYS = 14
        private const val SAMPLE_TRAINING_LOAD = 85.0
        private const val PREVIEW_PANEL_HEIGHT_DP = 940
        private const val COMPARE_PANEL_HEIGHT_DP = 760
    }
}
