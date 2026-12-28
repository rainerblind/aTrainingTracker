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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.testing.Tst

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verification tests for Option 1 Fitness & Physiology separation (`ATT-9627`, `REQ-SET-136.4`, `TST-SET-136.4`):
 * - Body Weight remains directly editable (`+`).
 * - Threshold summary cards (`HRrest`, `FTP`, `CP`, `W'`, `HRmax`, `LTHR`) omit duplicate `+` creation triggers
 *   and route **"Edit in Zones"** directly to the matching Zones tab (`0` = HR Run, `1` = HR Bike, `2` = Power Bike).
 * - Sport-specific `HRmax`/`LTHR` trends plot cleanly via [AthleteMetricsPlotMath.filterAndConvertSeries].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AthleteProfileThresholdsSeparationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-SET-136.4")
    fun resolveZonesTabForPlotMetric_mapsEveryMetricToAuthoritativeZonesTab_TST_SET_136_4() {
        assertEquals(0, resolveZonesTabForPlotMetric(PlotMetricType.WEIGHT))
        assertEquals(0, resolveZonesTabForPlotMetric(PlotMetricType.HR_REST))
        assertEquals(0, resolveZonesTabForPlotMetric(PlotMetricType.HR_MAX_RUN))
        assertEquals(0, resolveZonesTabForPlotMetric(PlotMetricType.LTHR_RUN))
        assertEquals(1, resolveZonesTabForPlotMetric(PlotMetricType.HR_MAX_BIKE))
        assertEquals(1, resolveZonesTabForPlotMetric(PlotMetricType.LTHR_BIKE))
        assertEquals(2, resolveZonesTabForPlotMetric(PlotMetricType.FTP))
        assertEquals(2, resolveZonesTabForPlotMetric(PlotMetricType.CP))
        assertEquals(2, resolveZonesTabForPlotMetric(PlotMetricType.W_PRIME))
        assertEquals(2, resolveZonesTabForPlotMetric(PlotMetricType.POWER_TO_WEIGHT))
    }

    @Test
    @Tst("TST-SET-136.4")
    fun plotMath_filtersSportSpecificHrMaxAndLthrSeriesChronologically_TST_SET_136_4() {
        val t1 = 1_750_000_000_000L
        val t2 = 1_755_000_000_000L
        val entries = listOf(
            AthleteMetricEntry(1L, t2, AthleteMetricType.HR_MAX_RUN_BPM, 194.0),
            AthleteMetricEntry(2L, t1, AthleteMetricType.HR_MAX_RUN_BPM, 190.0),
            AthleteMetricEntry(3L, t1, AthleteMetricType.HR_MAX_BIKE_BPM, 184.0),
            AthleteMetricEntry(4L, t1, AthleteMetricType.LTHR_RUN_BPM, 172.0),
            AthleteMetricEntry(5L, t1, AthleteMetricType.LTHR_BIKE_BPM, 166.0)
        )

        val runMax = AthleteMetricsPlotMath.filterAndConvertSeries(entries, PlotMetricType.HR_MAX_RUN, MetricsTimeRange.ALL, t2)
        assertEquals(listOf(190.0, 194.0), runMax.map { it.value })

        val bikeMax = AthleteMetricsPlotMath.filterAndConvertSeries(entries, PlotMetricType.HR_MAX_BIKE, MetricsTimeRange.ALL, t2)
        assertEquals(listOf(184.0), bikeMax.map { it.value })

        val runLthr = AthleteMetricsPlotMath.filterAndConvertSeries(entries, PlotMetricType.LTHR_RUN, MetricsTimeRange.ALL, t2)
        assertEquals(listOf(172.0), runLthr.map { it.value })

        val bikeLthr = AthleteMetricsPlotMath.filterAndConvertSeries(entries, PlotMetricType.LTHR_BIKE, MetricsTimeRange.ALL, t2)
        assertEquals(listOf(166.0), bikeLthr.map { it.value })
    }

    @Test
    @Tst("TST-SET-136.4")
    fun athleteProfileContent_keepsWeightEditable_andRoutesEditInZonesToMatchingTab_TST_SET_136_4() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val addLabel = context.getString(R.string.athlete_profile_add_entry)
        val editInZonesLabel = context.getString(R.string.athlete_profile_edit_in_zones)
        val now = 1_760_000_000_000L

        val navigatedTabs = mutableListOf<Int>()
        val selectedPlot = mutableListOf<PlotMetricType>()

        val uiState = AthleteProfileUiState(
            latestWeightEntry = AthleteMetricEntry(1L, now, AthleteMetricType.WEIGHT_KG, 72.0),
            latestHrRestEntry = AthleteMetricEntry(2L, now, AthleteMetricType.HR_REST_BPM, 50.0),
            latestFtpEntry = AthleteMetricEntry(3L, now, AthleteMetricType.FTP_WATTS, 280.0),
            latestCpEntry = AthleteMetricEntry(4L, now, AthleteMetricType.CP_WATTS, 270.0),
            latestWPrimeEntry = AthleteMetricEntry(5L, now, AthleteMetricType.W_PRIME_KJ, 19.0),
            latestHrMaxRunEntry = AthleteMetricEntry(6L, now, AthleteMetricType.HR_MAX_RUN_BPM, 192.0),
            latestHrMaxBikeEntry = AthleteMetricEntry(7L, now, AthleteMetricType.HR_MAX_BIKE_BPM, 184.0),
            latestLthrRunEntry = AthleteMetricEntry(8L, now, AthleteMetricType.LTHR_RUN_BPM, 172.0),
            latestLthrBikeEntry = AthleteMetricEntry(9L, now, AthleteMetricType.LTHR_BIKE_BPM, 166.0),
            selectedPlotMetric = PlotMetricType.FTP,
            enableCriticalPowerModel = true,
            filteredHistory = listOf(
                AthleteMetricEntry(1L, now, AthleteMetricType.WEIGHT_KG, 72.0),
                AthleteMetricEntry(3L, now, AthleteMetricType.FTP_WATTS, 280.0)
            )
        )

        val bodyTabIndex = resolveFitnessHubTabs(
            enablePmcModel = uiState.enablePmcModel,
            enableCardioPowerDynamics = uiState.enableCardioPowerDynamics,
            hasMmpBenchmarks = uiState.hasMmpBenchmarks
        ).indexOf(R.string.fitness_tab_body)

        composeRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = uiState,
                    onSelectPlotMetric = { selectedPlot.add(it) },
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    onNavigateToZones = { tab -> navigatedTabs.add(tab) },
                    initialTab = bodyTabIndex
                )
            }
        }
        composeRule.waitForIdle()

        // Only 2 '+' buttons exist: top-bar Body Weight add + Weight summary card (ZERO '+' on threshold cards!)
        composeRule.onAllNodesWithContentDescription(addLabel).assertCountEquals(2)

        // Prominent "Edit in Zones" CTA is visible and routes FTP -> Power Bike (tab 2)
        composeRule.onNodeWithTag("athlete_profile_edit_in_zones_cta").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(2), navigatedTabs)

        // Tapping HRmax (Bike) card selects its trend for charting
        composeRule.onNodeWithText("184 bpm").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(PlotMetricType.HR_MAX_BIKE), selectedPlot)

        // Edit in Zones icons exist on threshold cards (HRrest, FTP, CP, W', HRmax Run/Bike, LTHR Run/Bike = 8)
        composeRule.onAllNodesWithContentDescription(editInZonesLabel).assertCountEquals(8)
    }

    @Test
    @Tst("TST-SET-136.4")
    fun athleteProfileContent_groupsHrSummaryCardsAbovePowerBlock_andAlignsProgressionChips_TST_SET_136_4() {
        val now = 1_760_000_000_000L
        val uiState = AthleteProfileUiState(
            latestWeightEntry = AthleteMetricEntry(1L, now, AthleteMetricType.WEIGHT_KG, 72.0),
            latestHrRestEntry = AthleteMetricEntry(2L, now, AthleteMetricType.HR_REST_BPM, 50.0),
            latestFtpEntry = AthleteMetricEntry(3L, now, AthleteMetricType.FTP_WATTS, 280.0),
            currentPowerToWeight = 280.0 / 72.0,
            latestPowerToWeightTimestampMs = now,
            latestCpEntry = AthleteMetricEntry(4L, now, AthleteMetricType.CP_WATTS, 270.0),
            latestWPrimeEntry = AthleteMetricEntry(5L, now, AthleteMetricType.W_PRIME_KJ, 19.0),
            latestHrMaxRunEntry = AthleteMetricEntry(6L, now, AthleteMetricType.HR_MAX_RUN_BPM, 192.0),
            latestHrMaxBikeEntry = AthleteMetricEntry(7L, now, AthleteMetricType.HR_MAX_BIKE_BPM, 184.0),
            latestLthrRunEntry = AthleteMetricEntry(8L, now, AthleteMetricType.LTHR_RUN_BPM, 172.0),
            latestLthrBikeEntry = AthleteMetricEntry(9L, now, AthleteMetricType.LTHR_BIKE_BPM, 166.0),
            selectedPlotMetric = PlotMetricType.HR_REST,
            enableCriticalPowerModel = true
        )

        val bodyTabIndex = resolveFitnessHubTabs(
            enablePmcModel = uiState.enablePmcModel,
            enableCardioPowerDynamics = uiState.enableCardioPowerDynamics,
            hasMmpBenchmarks = uiState.hasMmpBenchmarks
        ).indexOf(R.string.fitness_tab_body)

        composeRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = uiState,
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    onNavigateToZones = {},
                    initialTab = bodyTabIndex
                )
            }
        }
        composeRule.waitForIdle()

        val weightBounds = composeRule.onNodeWithTag("summary_card_weight").getUnclippedBoundsInRoot()
        val hrRestBounds = composeRule.onNodeWithTag("summary_card_hr_rest").getUnclippedBoundsInRoot()
        val hrMaxRunBounds = composeRule.onNodeWithTag("summary_card_hr_max_run").getUnclippedBoundsInRoot()
        val hrMaxBikeBounds = composeRule.onNodeWithTag("summary_card_hr_max_bike").getUnclippedBoundsInRoot()
        val lthrRunBounds = composeRule.onNodeWithTag("summary_card_lthr_run").getUnclippedBoundsInRoot()
        val lthrBikeBounds = composeRule.onNodeWithTag("summary_card_lthr_bike").getUnclippedBoundsInRoot()
        val ftpBounds = composeRule.onNodeWithTag("summary_card_ftp").getUnclippedBoundsInRoot()
        val wPerKgBounds = composeRule.onNodeWithTag("summary_card_w_per_kg").getUnclippedBoundsInRoot()
        val cpBounds = composeRule.onNodeWithTag("summary_card_cp").getUnclippedBoundsInRoot()
        val wPrimeBounds = composeRule.onNodeWithTag("summary_card_w_prime").getUnclippedBoundsInRoot()

        // Row 1: Weight (left) | Resting HR (right)
        assertTrue("Weight ($weightBounds) must sit left of Resting HR ($hrRestBounds)", weightBounds.right <= hrRestBounds.left)
        assertEquals("Weight and Resting HR must share Row 1 top", weightBounds.top.value, hrRestBounds.top.value, 1f)

        // Row 2: Max HR Run (left) | Max HR Bike (right) directly below Row 1
        assertTrue("Max HR Run ($hrMaxRunBounds) must sit left of Max HR Bike ($hrMaxBikeBounds)", hrMaxRunBounds.right <= hrMaxBikeBounds.left)
        assertEquals("Max HR Run and Bike must share Row 2 top", hrMaxRunBounds.top.value, hrMaxBikeBounds.top.value, 1f)
        assertTrue("Max HR row ($hrMaxRunBounds) must sit below Resting HR row ($hrRestBounds)", hrMaxRunBounds.top >= hrRestBounds.bottom)

        // Row 3: LTHR Run (left) | LTHR Bike (right) directly below Row 2 (completing HR block)
        assertTrue("LTHR Run ($lthrRunBounds) must sit left of LTHR Bike ($lthrBikeBounds)", lthrRunBounds.right <= lthrBikeBounds.left)
        assertEquals("LTHR Run and Bike must share Row 3 top", lthrRunBounds.top.value, lthrBikeBounds.top.value, 1f)
        assertTrue("LTHR row ($lthrRunBounds) must sit below Max HR row ($hrMaxRunBounds)", lthrRunBounds.top >= hrMaxRunBounds.bottom)

        // Row 4: FTP (left) | W/kg (right) below HR block
        assertTrue("FTP ($ftpBounds) must sit left of W/kg ($wPerKgBounds)", ftpBounds.right <= wPerKgBounds.left)
        assertEquals("FTP and W/kg must share Row 4 top", ftpBounds.top.value, wPerKgBounds.top.value, 1f)
        assertTrue("FTP row ($ftpBounds) must sit below LTHR row ($lthrRunBounds)", ftpBounds.top >= lthrRunBounds.bottom)

        // Row 5: CP (left) | W' (right) directly below Row 4 (completing Power block)
        assertTrue("CP ($cpBounds) must sit left of W' ($wPrimeBounds)", cpBounds.right <= wPrimeBounds.left)
        assertEquals("CP and W' must share Row 5 top", cpBounds.top.value, wPrimeBounds.top.value, 1f)
        assertTrue("CP row ($cpBounds) must sit below FTP row ($ftpBounds)", cpBounds.top >= ftpBounds.bottom)

        // Progression metric filter chips align with card order: Weight, Resting HR, FTP, W/kg, CP, W'
        composeRule.onNodeWithTag("body_thresholds_list")
            .performScrollToNode(hasTestTag("progression_chip_WEIGHT"))
        composeRule.waitForIdle()
        val chipWeight = composeRule.onNodeWithTag("progression_chip_WEIGHT").getUnclippedBoundsInRoot()
        val chipHrRest = composeRule.onNodeWithTag("progression_chip_HR_REST").getUnclippedBoundsInRoot()
        val chipFtp = composeRule.onNodeWithTag("progression_chip_FTP").getUnclippedBoundsInRoot()
        val chipWPerKg = composeRule.onNodeWithTag("progression_chip_POWER_TO_WEIGHT").getUnclippedBoundsInRoot()
        val chipCp = composeRule.onNodeWithTag("progression_chip_CP").getUnclippedBoundsInRoot()
        val chipWPrime = composeRule.onNodeWithTag("progression_chip_W_PRIME").getUnclippedBoundsInRoot()

        assertTrue("Chip order: Weight < Resting HR", chipWeight.right <= chipHrRest.left)
        assertTrue("Chip order: Resting HR < FTP", chipHrRest.right <= chipFtp.left)
        assertTrue("Chip order: FTP < W/kg", chipFtp.right <= chipWPerKg.left)
        assertTrue("Chip order: W/kg < CP", chipWPerKg.right <= chipCp.left)
        assertTrue("Chip order: CP < W'", chipCp.right <= chipWPrime.left)
    }

    @Test
    @Tst("TST-SET-136.4")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp", application = Application::class)
    fun athleteProfileContent_germanStressLocale_rendersGroupedHrBlockAbovePowerWithoutOverlap_TST_SET_136_4() {
        val now = 1_760_000_000_000L
        val uiState = AthleteProfileUiState(
            latestWeightEntry = AthleteMetricEntry(1L, now, AthleteMetricType.WEIGHT_KG, 72.5),
            latestHrRestEntry = AthleteMetricEntry(2L, now, AthleteMetricType.HR_REST_BPM, 48.0),
            latestFtpEntry = AthleteMetricEntry(3L, now, AthleteMetricType.FTP_WATTS, 285.0),
            currentPowerToWeight = 285.0 / 72.5,
            latestPowerToWeightTimestampMs = now,
            latestCpEntry = AthleteMetricEntry(4L, now, AthleteMetricType.CP_WATTS, 275.0),
            latestWPrimeEntry = AthleteMetricEntry(5L, now, AthleteMetricType.W_PRIME_KJ, 18.5),
            latestHrMaxRunEntry = AthleteMetricEntry(6L, now, AthleteMetricType.HR_MAX_RUN_BPM, 192.0),
            latestHrMaxBikeEntry = AthleteMetricEntry(7L, now, AthleteMetricType.HR_MAX_BIKE_BPM, 186.0),
            latestLthrRunEntry = AthleteMetricEntry(8L, now, AthleteMetricType.LTHR_RUN_BPM, 174.0),
            latestLthrBikeEntry = AthleteMetricEntry(9L, now, AthleteMetricType.LTHR_BIKE_BPM, 168.0),
            selectedPlotMetric = PlotMetricType.HR_REST,
            enableCriticalPowerModel = true
        )

        val bodyTabIndex = resolveFitnessHubTabs(
            enablePmcModel = uiState.enablePmcModel,
            enableCardioPowerDynamics = uiState.enableCardioPowerDynamics,
            hasMmpBenchmarks = uiState.hasMmpBenchmarks
        ).indexOf(R.string.fitness_tab_body)

        composeRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = uiState,
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    onNavigateToZones = {},
                    initialTab = bodyTabIndex
                )
            }
        }
        composeRule.waitForIdle()

        // Verify German titles render cleanly and HR block sits above Power block
        composeRule.onNodeWithText("HFmax (Laufen)").assertIsDisplayed()
        composeRule.onNodeWithText("HFmax (Rad)").assertIsDisplayed()
        composeRule.onNodeWithText("LTHR (Laufen)").assertIsDisplayed()
        composeRule.onNodeWithText("LTHR (Rad)").assertIsDisplayed()

        val hrRestBounds = composeRule.onNodeWithTag("summary_card_hr_rest").getUnclippedBoundsInRoot()
        val hrMaxRunBounds = composeRule.onNodeWithTag("summary_card_hr_max_run").getUnclippedBoundsInRoot()
        val lthrRunBounds = composeRule.onNodeWithTag("summary_card_lthr_run").getUnclippedBoundsInRoot()
        val ftpBounds = composeRule.onNodeWithTag("summary_card_ftp").getUnclippedBoundsInRoot()
        val cpBounds = composeRule.onNodeWithTag("summary_card_cp").getUnclippedBoundsInRoot()

        assertTrue("DE: HFmax below Ruhe-HF", hrMaxRunBounds.top >= hrRestBounds.bottom)
        assertTrue("DE: LTHR below HFmax", lthrRunBounds.top >= hrMaxRunBounds.bottom)
        assertTrue("DE: FTP below LTHR", ftpBounds.top >= lthrRunBounds.bottom)
        assertTrue("DE: CP below FTP", cpBounds.top >= ftpBounds.bottom)
    }

    @Test
    @Tst("TST-SET-136.4")
    fun athleteProfileContent_omitsUnconfiguredHrAndCpRowsCleanly_TST_SET_136_4() {
        val now = 1_760_000_000_000L
        val uiState = AthleteProfileUiState(
            latestWeightEntry = AthleteMetricEntry(1L, now, AthleteMetricType.WEIGHT_KG, 72.0),
            latestHrRestEntry = AthleteMetricEntry(2L, now, AthleteMetricType.HR_REST_BPM, 50.0),
            latestFtpEntry = AthleteMetricEntry(3L, now, AthleteMetricType.FTP_WATTS, 280.0),
            currentPowerToWeight = 280.0 / 72.0,
            latestPowerToWeightTimestampMs = now,
            enableCriticalPowerModel = false
        )

        val bodyTabIndex = resolveFitnessHubTabs(
            enablePmcModel = uiState.enablePmcModel,
            enableCardioPowerDynamics = uiState.enableCardioPowerDynamics,
            hasMmpBenchmarks = uiState.hasMmpBenchmarks
        ).indexOf(R.string.fitness_tab_body)

        composeRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = uiState,
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    onNavigateToZones = {},
                    initialTab = bodyTabIndex
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("summary_card_hr_max_run").assertDoesNotExist()
        composeRule.onNodeWithTag("summary_card_lthr_run").assertDoesNotExist()
        composeRule.onNodeWithTag("summary_card_cp").assertDoesNotExist()
        composeRule.onNodeWithTag("summary_card_w_prime").assertDoesNotExist()

        val weightBounds = composeRule.onNodeWithTag("summary_card_weight").getUnclippedBoundsInRoot()
        val ftpBounds = composeRule.onNodeWithTag("summary_card_ftp").getUnclippedBoundsInRoot()
        assertTrue("FTP row must sit cleanly below Row 1 when optional HR rows are omitted", ftpBounds.top >= weightBounds.bottom)

        // Scroll to Progression card so chip assertions are non-vacuous
        composeRule.onNodeWithTag("body_thresholds_list")
            .performScrollToNode(hasTestTag("progression_chip_WEIGHT"))
        composeRule.waitForIdle()
        val chipWeight = composeRule.onNodeWithTag("progression_chip_WEIGHT").getUnclippedBoundsInRoot()
        val chipHrRest = composeRule.onNodeWithTag("progression_chip_HR_REST").getUnclippedBoundsInRoot()
        val chipFtp = composeRule.onNodeWithTag("progression_chip_FTP").getUnclippedBoundsInRoot()
        val chipWPerKg = composeRule.onNodeWithTag("progression_chip_POWER_TO_WEIGHT").getUnclippedBoundsInRoot()
        assertTrue("Chip order (CP off): Weight < Resting HR", chipWeight.right <= chipHrRest.left)
        assertTrue("Chip order (CP off): Resting HR < FTP", chipHrRest.right <= chipFtp.left)
        assertTrue("Chip order (CP off): FTP < W/kg", chipFtp.right <= chipWPerKg.left)

        composeRule.onNodeWithTag("progression_chip_CP").assertDoesNotExist()
        composeRule.onNodeWithTag("progression_chip_W_PRIME").assertDoesNotExist()
    }
}
