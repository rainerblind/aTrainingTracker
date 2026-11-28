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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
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

    companion object {
        private const val HIGH_ARTIFACT_PCT = 7.4
        private const val COHORT_YEAR = 2026
        private const val COHORT_MONTH = 11
        private const val COHORT_DAYS = 14
        private const val SAMPLE_TRAINING_LOAD = 85.0
        private const val PREVIEW_PANEL_HEIGHT_DP = 940
    }
}
