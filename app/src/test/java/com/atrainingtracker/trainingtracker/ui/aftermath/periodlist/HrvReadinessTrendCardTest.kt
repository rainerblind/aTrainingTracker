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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI contract and 9-language translation parity tests for [HrvReadinessTrendCard]
 * pursuant to REQ-PER-033, TST-PER-041, and REQ-UI-2829.3 (`ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class HrvReadinessTrendCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2829.3")
    fun testHrvReadinessTrendCard_rendersInteractiveControlsAndEmptyPostureFallback() {
        val samplePoints = listOf(
            HrvTrendPoint("2026-12-01", 1L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0, restingHrBpm = 52),
            HrvTrendPoint("2026-12-02", 2L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0, restingHrBpm = 50),
            HrvTrendPoint("2026-12-03", 3L, 4.35, 4.12, 3.85, 4.25, ReadinessStatus.ABOVE_NORMAL, 85.0, restingHrBpm = 49)
        )
        val ecgSeries = HrvTrendSeries(
            posture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = samplePoints,
            availablePostures = listOf(HrvPosture.SUPINE, HrvPosture.SEATED),
            sensorModality = HrvSensorModality.ECG,
            availableModalities = listOf(HrvSensorModality.ECG, HrvSensorModality.OPTICAL_PPI),
            yMin = 3.6,
            yMax = 4.5,
            maxTrainingLoad = 85.0
        )
        val emptySeatedSeries = ecgSeries.copy(
            posture = HrvPosture.SEATED,
            points = emptyList()
        )
        val fullSeries = ecgSeries.copy(
            seriesByModality = mapOf(
                HrvSensorModality.ECG to ecgSeries,
                HrvSensorModality.OPTICAL_PPI to ecgSeries.copy(sensorModality = HrvSensorModality.OPTICAL_PPI)
            )
        )

        var selectedPosture by mutableStateOf(HrvPosture.SUPINE)
        var metricMode by mutableStateOf(HrvTrendMetricMode.LN_RMSSD)
        var showTrainingLoad by mutableStateOf(true)
        var showRestingHr by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                HrvReadinessTrendCard(
                    series = if (selectedPosture == HrvPosture.SEATED) emptySeatedSeries else fullSeries,
                    selectedPosture = selectedPosture,
                    onSelectPosture = { selectedPosture = it },
                    metricMode = metricMode,
                    onSelectMetricMode = { metricMode = it },
                    showTrainingLoad = showTrainingLoad,
                    onToggleTrainingLoad = { showTrainingLoad = it },
                    showRestingHr = showRestingHr,
                    onToggleRestingHr = { showRestingHr = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("hrv_readiness_trend_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_cohort_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_modality_selector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_metric_selector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()

        // Toggle metric mode to rMSSD
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_readiness_metric_rmssd)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(HrvTrendMetricMode.RMSSD, metricMode)

        // Switch modality to Optical PPI and confirm badge updates
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_modality_optical_ppi_short)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hrv_trend_optical_badge").assertIsDisplayed()

        // Toggle Resting HR overlay on -> title and legend update
        composeTestRule.onNodeWithTag("hrv_trend_resting_hr_switch").performClick()
        composeTestRule.waitForIdle()
        assertTrue(showRestingHr)
        composeTestRule.onNodeWithTag("hrv_trend_resting_hr_legend").assertIsDisplayed()

        // Switch posture to Seated (empty points) -> empty-state posture message renders
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_posture_seated)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(HrvPosture.SEATED, selectedPosture)
        val seatedLabel = context.getString(R.string.morning_hrv_posture_seated)
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_readiness_no_entries_posture, seatedLabel))
            .assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testNineLocaleLocalizationParity_allHrvReadinessTrendStringsPresent() {
        val locales = listOf(
            "values",
            "values-de",
            "values-es",
            "values-fr",
            "values-it",
            "values-ja",
            "values-nl",
            "values-pl",
            "values-pt"
        )
        val requiredKeys = listOf(
            "hrv_readiness_metric_ln_rmssd",
            "hrv_readiness_metric_rmssd",
            "hrv_readiness_no_entries_posture",
            "hrv_readiness_rolling_avg_label",
            "hrv_readiness_swc_baseline_label",
            "hrv_readiness_toggle_training_load",
            "hrv_readiness_toggle_resting_hr",
            "hrv_readiness_rhr_axis_unit",
            "hrv_readiness_trend_subtitle",
            "hrv_readiness_trend_title",
            "hrv_readiness_trend_title_with_rhr",
            "morning_hrv_posture_overnight_wearable",
            "morning_hrv_posture_seated",
            "morning_hrv_posture_standing",
            "morning_hrv_posture_supine",
            "morning_hrv_optical_guidance_title",
            "morning_hrv_optical_guidance_desc",
            "morning_hrv_optical_guidance_desc_optical_only",
            "morning_hrv_active_slot_optical_body",
            "morning_hrv_active_slot_optical_body_optical_only",
            "morning_hrv_optical_artifact_warning_desc",
            "hrv_modality_ecg_short",
            "hrv_modality_optical_ppi_short",
            "hrv_modality_optical_ppi_badge",
            "morning_hrv_tag_alcohol_with_portions",
            "morning_hrv_alcohol_portions_label"
        )

        locales.forEach { localeDir ->
            val strings = LocalizationTestCache.getStrings(localeDir, "strings_hrv.xml")
            requiredKeys.forEach { key ->
                val value = strings[key]
                assertNotNull("Missing string '$key' in $localeDir/strings_hrv.xml", value)
                assertTrue("Blank string '$key' in $localeDir/strings_hrv.xml", value!!.isNotBlank())
            }
        }
    }
}
