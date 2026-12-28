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

import android.graphics.Bitmap
import com.atrainingtracker.testing.GoldenScreenshotOutput
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Compose UI & Rule 8.5 Light/Dark/AMOLED visual verification for [AthleteMmpCurveCard]
 * and its integration into [AthleteProfileContent] (`REQ-SET-138`, `TST-SET-138.3`, `TST-SET-138.4`, `ATT-9721`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w820dp-h1100dp-xhdpi")
class AthleteMmpCurveCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val recentBenchmarks = listOf(
        AthleteMmpBenchmark(5, 710.0, 101L, "Evening Sprint Ride", 1_789_000_000_000L),
        AthleteMmpBenchmark(60, 425.0, 102L, "Hill Repeats", 1_789_500_000_000L),
        AthleteMmpBenchmark(300, 325.0, 103L, "VO2max Intervals", 1_790_000_000_000L),
        AthleteMmpBenchmark(1200, 282.0, 104L, "20m FTP Test", 1_790_500_000_000L)
    )

    private val allTimeBenchmarks = listOf(
        AthleteMmpBenchmark(5, 780.0, 51L, "Summer Criterium", 1_775_000_000_000L),
        AthleteMmpBenchmark(60, 460.0, 52L, "KOM Attempt", 1_778_000_000_000L),
        AthleteMmpBenchmark(300, 345.0, 53L, "Alpine Climb", 1_780_000_000_000L),
        AthleteMmpBenchmark(1200, 295.0, 54L, "Season Peak TT", 1_782_000_000_000L)
    )

    private val longitudinalDensityGrid: MmpDensityGrid =
        MmpDensityCalculator.computeGridFromDurationSamples(
            samplesByDurationSec = mapOf(
                5 to listOf(520.0, 540.0, 545.0, 550.0, 555.0, 560.0, 570.0, 590.0, 620.0, 650.0, 710.0),
                60 to listOf(310.0, 325.0, 330.0, 335.0, 340.0, 345.0, 350.0, 360.0, 375.0, 395.0, 425.0),
                300 to listOf(232.0, 236.0, 238.0, 240.0, 240.0, 242.0, 244.0, 246.0, 250.0, 255.0, 325.0),
                1200 to listOf(205.0, 210.0, 212.0, 215.0, 218.0, 220.0, 222.0, 225.0, 232.0, 248.0, 282.0)
            ),
            minSamplesPerColumn = AthleteMmpBenchmarkQueries.MIN_WORKOUTS_FOR_DENSITY
        )

    private fun assertMmpCardNotVisibleOnBodyTab() {
        // HorizontalPager uses beyondViewportPageCount = 1, so adjacent MMP may be pre-composed offscreen while on Body.
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertIsNotDisplayed()
        composeTestRule
            .onAllNodes(hasTestTag("athlete_mmp_curve_card") and hasAnyAncestor(hasTestTag("body_thresholds_list")))
            .assertCountEquals(0)
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteProfileContent_hidesMmpCardWhenNoPowerWorkouts_TST_SET_138_3() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(hasMmpBenchmarks = false),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertDoesNotExist()
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteProfileContent_showsMmpCardAndHandlesWindowSwitchAndTapToWorkout_TST_SET_138_3() {
        val selectedWindows = mutableListOf<MmpTimeWindow>()
        val navigatedWorkoutIds = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        latestWeightEntry = AthleteMetricEntry(1L, 1_790_000_000_000L, AthleteMetricType.WEIGHT_KG, 72.0),
                        latestCpEntry = AthleteMetricEntry(2L, 1_790_000_000_000L, AthleteMetricType.CP_WATTS, 280.0),
                        latestWPrimeEntry = AthleteMetricEntry(3L, 1_790_000_000_000L, AthleteMetricType.W_PRIME_KJ, 20.0),
                        enablePmcModel = true,
                        enableCriticalPowerModel = true,
                        selectedMmpTimeWindow = MmpTimeWindow.LAST_42_DAYS,
                        selectedMmpBenchmarks = recentBenchmarks,
                        allTimeMmpBenchmarks = allTimeBenchmarks,
                        hasMmpBenchmarks = true
                    ),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectMmpTimeWindow = { selectedWindows.add(it) },
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    onNavigateToWorkoutDetail = { navigatedWorkoutIds.add(it) }
                )
            }
        }

        // Default landing tab is PMC; tab bar order is PMC -> HRV -> Wellness -> Body -> MMP
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertIsSelected()
        val pmcLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").fetchSemanticsNode().boundsInRoot.left
        val hrvLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").fetchSemanticsNode().boundsInRoot.left
        val wellnessLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").fetchSemanticsNode().boundsInRoot.left
        val bodyLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_body").fetchSemanticsNode().boundsInRoot.left
        val mmpLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").fetchSemanticsNode().boundsInRoot.left
        assertTrue(
            "Tabs must follow daily-workflow order PMC < HRV < Wellness < Body < MMP (pmc=$pmcLeft, hrv=$hrvLeft, wellness=$wellnessLeft, body=$bodyLeft, mmp=$mmpLeft)",
            pmcLeft < hrvLeft && hrvLeft < wellnessLeft && wellnessLeft < bodyLeft && bodyLeft < mmpLeft
        )

        // Body & Thresholds tab must NOT host the MMP card
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").assertIsSelected()
        assertMmpCardNotVisibleOnBodyTab()

        // Navigate to the dedicated conditional Power Curve (MMP) tab
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertIsSelected()

        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_selected").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_all_time").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_cp_model").assertIsDisplayed()
        composeTestRule.onNodeWithText("710 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("325 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("282 W").assertIsDisplayed()

        // Switch time window to YTD
        composeTestRule.onNodeWithTag("athlete_mmp_window_YEAR_TO_DATE").performClick()
        assertEquals(listOf(MmpTimeWindow.YEAR_TO_DATE), selectedWindows)

        // Tap 5m benchmark tile -> navigates to workoutId 103L
        composeTestRule.onNodeWithTag("athlete_mmp_benchmark_300s").performClick()
        assertEquals(listOf(103L), navigatedWorkoutIds)
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteProfileContent_preservesSelectedTabWhenMmpTabAppearsAndClampsWhenRemoved_TST_SET_138_3() {
        var hasMmp by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        enablePmcModel = false,
                        enableCardioPowerDynamics = true,
                        selectedMmpTimeWindow = MmpTimeWindow.LAST_42_DAYS,
                        selectedMmpBenchmarks = if (hasMmp) recentBenchmarks else emptyList(),
                        allTimeMmpBenchmarks = if (hasMmp) allTimeBenchmarks else emptyList(),
                        hasMmpBenchmarks = hasMmp
                    ),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> }
                )
            }
        }

        // Select Cardio-Power while MMP tab is absent ([Body, HRV, Cardio-Power])
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fitness_hub_tab_cardio_power").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_cardio_power").assertIsSelected()

        // Async MMP load completes -> MMP tab inserted before Cardio-Power; selection stays anchored on Cardio-Power
        hasMmp = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertExists()
        composeTestRule.onNodeWithTag("fitness_hub_tab_cardio_power").assertIsSelected()

        // Switch to MMP tab, then remove all power workouts -> MMP tab disappears and pager clamps cleanly
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertIsDisplayed()

        hasMmp = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertDoesNotExist()
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2826.2")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp")
    fun athleteProfileContent_germanStressLocale_rendersDedicatedMmpTabCleanly_TST_SET_138_3() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        enablePmcModel = true,
                        enableCardioPowerDynamics = true,
                        selectedMmpTimeWindow = MmpTimeWindow.LAST_42_DAYS,
                        selectedMmpBenchmarks = recentBenchmarks,
                        allTimeMmpBenchmarks = allTimeBenchmarks,
                        hasMmpBenchmarks = true
                    ),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> }
                )
            }
        }

        // Body & Thresholds (Körper & Schwellen) stays uncluttered; German MMP tab is present and opens AthleteMmpCurveCard
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertMmpCardNotVisibleOnBodyTab()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp")
            .performScrollTo()
            .assertTextEquals("Leistungskurve (MMP)")
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteMmpCurveCard_omitsCpLegendWhenDisabledOrUnset_andOmitsDuplicateAllTimeLegendOnAllTime_TST_SET_138_2() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column {
                    AthleteMmpCurveCard(
                        selectedWindow = MmpTimeWindow.ALL_TIME,
                        selectedBenchmarks = allTimeBenchmarks,
                        allTimeBenchmarks = allTimeBenchmarks,
                        athleteWeightKg = null,
                        enableCriticalPowerModel = false,
                        cpWatts = 280.0,
                        wPrimeKj = 20.0,
                        onSelectWindow = {},
                        onBenchmarkClick = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("athlete_mmp_legend_selected").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_all_time").assertDoesNotExist()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_cp_model").assertDoesNotExist()
        composeTestRule.onNodeWithText("780 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("305 W").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun rendersLightDarkAndAmoledPreviewPngForVisualInspection_TST_SET_138_4() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(790.dp)
                    .background(Color(0xFF777777))
                    .padding(8.dp)
                    .testTag("att_9721_athlete_mmp_preview_grid"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        PreviewColumn(title = "Light Theme — 42d + CP/W' & All-Time")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(
                        color = Color.Black,
                        modifier = Modifier.weight(1f)
                    ) {
                        PreviewColumn(title = "Dark / AMOLED — 42d + CP/W' & All-Time")
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att_9721_athlete_mmp_preview_grid")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9721_athlete_mmp_card_preview.png"
        )

        assertTrue("Preview PNG must exist", outFile.exists())
        assertTrue("Preview PNG must be non-empty", outFile.length() > 0)
        assertTrue("Rendered bitmap width must exceed 400px", bmp.width > 400)
    }

    @Composable
    private fun PreviewColumn(title: String) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            // 1. 42d vs All-Time PR + CP/W' theoretical hyperbola + W/kg attribution
            AthleteMmpCurveCard(
                selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                selectedBenchmarks = recentBenchmarks,
                allTimeBenchmarks = allTimeBenchmarks,
                athleteWeightKg = 72.0,
                enableCriticalPowerModel = true,
                cpWatts = 280.0,
                wPrimeKj = 20.0,
                onSelectWindow = {},
                onBenchmarkClick = {}
            )

            // 2. All-Time PR view without CP/W' overlay (no redundant dashed duplicate)
            AthleteMmpCurveCard(
                selectedWindow = MmpTimeWindow.ALL_TIME,
                selectedBenchmarks = allTimeBenchmarks,
                allTimeBenchmarks = allTimeBenchmarks,
                athleteWeightKg = 72.0,
                enableCriticalPowerModel = false,
                cpWatts = null,
                wPrimeKj = null,
                onSelectWindow = {},
                onBenchmarkClick = {}
            )
        }
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteMmpCurveCard_densityToggleAndScrubReadout_workAndResetOnWindowChange_TST_SET_140_2() {
        val toggleEvents = mutableListOf<Boolean>()
        var showDensity by mutableStateOf(true)
        var activeWindow by mutableStateOf(MmpTimeWindow.LAST_42_DAYS)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteMmpCurveCard(
                    selectedWindow = activeWindow,
                    selectedBenchmarks = recentBenchmarks,
                    allTimeBenchmarks = allTimeBenchmarks,
                    athleteWeightKg = 72.0,
                    enableCriticalPowerModel = true,
                    cpWatts = 280.0,
                    wPrimeKj = 20.0,
                    onSelectWindow = { activeWindow = it },
                    onBenchmarkClick = {},
                    densityGrid = longitudinalDensityGrid,
                    showDensityHeatmap = showDensity,
                    onShowDensityHeatmapChange = { enabled ->
                        showDensity = enabled
                        toggleEvents.add(enabled)
                    }
                )
            }
        }

        // Toggle pill and density/median legends are visible by default
        composeTestRule.onNodeWithTag("athlete_mmp_density_toggle").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_median").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_density").assertIsDisplayed()

        // Tap center of Canvas to activate interactive scrub readout showing Duration, Max, Median, W/kg, and sample count
        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("athlete_mmp_scrub_readout")) and hasText("Max ", substring = true)
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("athlete_mmp_scrub_readout")) and hasText("Median ", substring = true)
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("athlete_mmp_scrub_readout")) and hasText("11 rides", substring = true)
        ).assertIsDisplayed()

        // Toggling Density OFF hides heatmap/median legends and omits Median from scrub readout
        composeTestRule.onNodeWithTag("athlete_mmp_density_toggle").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(false), toggleEvents)
        composeTestRule.onNodeWithTag("athlete_mmp_density_toggle").assertIsNotSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_median").assertDoesNotExist()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_density").assertDoesNotExist()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("athlete_mmp_scrub_readout")) and hasText("Median ", substring = true)
        ).assertDoesNotExist()

        // Dismiss scrub bar cleanly
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_dismiss").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertDoesNotExist()

        // Re-tap scrub bar and switch time window -> stale scrub bar clears automatically
        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_mmp_window_YEAR_TO_DATE").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteMmpCurveCard_hidesDensityToggleAndLegendsWhenUnavailable_TST_SET_140_2() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteMmpCurveCard(
                    selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                    selectedBenchmarks = recentBenchmarks,
                    allTimeBenchmarks = allTimeBenchmarks,
                    athleteWeightKg = 72.0,
                    enableCriticalPowerModel = false,
                    cpWatts = null,
                    wPrimeKj = null,
                    onSelectWindow = {},
                    onBenchmarkClick = {},
                    densityGrid = MmpDensityGrid.EMPTY,
                    showDensityHeatmap = true
                )
            }
        }

        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_mmp_density_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_median").assertDoesNotExist()
        composeTestRule.onNodeWithTag("athlete_mmp_legend_density").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteMmpCurveCard_rendersLongitudinalDensityLightAndAmoledPreviewPng_TST_SET_140_3() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(790.dp)
                    .background(Color(0xFF777777))
                    .padding(8.dp)
                    .testTag("att_9821_density_preview_grid"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Light Theme — Longitudinal MMP Density",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            AthleteMmpCurveCard(
                                selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                                selectedBenchmarks = recentBenchmarks,
                                allTimeBenchmarks = allTimeBenchmarks,
                                athleteWeightKg = 72.0,
                                enableCriticalPowerModel = true,
                                cpWatts = 280.0,
                                wPrimeKj = 20.0,
                                onSelectWindow = {},
                                onBenchmarkClick = {},
                                densityGrid = longitudinalDensityGrid,
                                showDensityHeatmap = true
                            )
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(
                        color = Color.Black,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "AMOLED Dark — Longitudinal MMP Density",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            AthleteMmpCurveCard(
                                selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                                selectedBenchmarks = recentBenchmarks,
                                allTimeBenchmarks = allTimeBenchmarks,
                                athleteWeightKg = 72.0,
                                enableCriticalPowerModel = true,
                                cpWatts = 280.0,
                                wPrimeKj = 20.0,
                                onSelectWindow = {},
                                onBenchmarkClick = {},
                                densityGrid = longitudinalDensityGrid,
                                showDensityHeatmap = true
                            )
                        }
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att_9821_density_preview_grid")
            .captureToImage()
            .asAndroidBitmap()

        // Write strictly to gitignored build outputs so running unit tests leaves git status 100% clean
        val repoRoot = if (File("..", "app/build").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "app/build/outputs/test_previews/ATT-9821_density_light_amoled.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("Preview PNG must exist", outFile.exists())
        assertTrue("Preview PNG must be non-empty", outFile.length() > 0)
        assertTrue("Rendered bitmap width must exceed 400px", bmp.width > 400)
    }

    @Test
    @Tst("TST-UI-2826.2")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp-xxhdpi")
    fun athleteMmpCurveCard_germanLocale360dpDark_rendersDensityAndScrubWithoutClipping_TST_SET_140_3() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("att_9821_density_de_dark")
                ) {
                    AthleteMmpCurveCard(
                        selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                        selectedBenchmarks = recentBenchmarks,
                        allTimeBenchmarks = allTimeBenchmarks,
                        athleteWeightKg = 72.0,
                        enableCriticalPowerModel = true,
                        cpWatts = 280.0,
                        wPrimeKj = 20.0,
                        onSelectWindow = {},
                        onBenchmarkClick = {},
                        densityGrid = longitudinalDensityGrid,
                        showDensityHeatmap = true,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("athlete_mmp_density_toggle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performTouchInput { click(center) }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("athlete_mmp_scrub_readout")) and hasText("11 Fahrten", substring = true)
        ).assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("att_9821_density_de_dark")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "app/build").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "app/build/outputs/test_previews/ATT-9821_density_de_dark_360dp.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("German preview PNG must exist", outFile.exists())
        assertTrue("German preview PNG must be non-empty", outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteProfileContent_horizontalSwipeOnMmpCanvasSlidesHorizontalPager_TST_SET_140_2() {
        val mmpTabIndex = resolveFitnessHubTabs(
            enablePmcModel = true,
            enableCardioPowerDynamics = true,
            hasMmpBenchmarks = true
        ).indexOf(R.string.fitness_tab_mmp)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        enablePmcModel = true,
                        enableCardioPowerDynamics = true,
                        selectedMmpTimeWindow = MmpTimeWindow.LAST_42_DAYS,
                        selectedMmpBenchmarks = recentBenchmarks,
                        allTimeMmpBenchmarks = allTimeBenchmarks,
                        selectedMmpDensityGrid = longitudinalDensityGrid,
                        showMmpDensityHeatmap = true,
                        hasMmpBenchmarks = true
                    ),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    initialTab = mmpTabIndex
                )
            }
        }

        // Start directly on Power Curve (MMP) tab
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").assertIsDisplayed()

        // Swipe left directly across the MMP chart canvas -> must advance HorizontalPager to Cardio-Power without trapping
        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performTouchInput {
            swipeLeft(startX = right - 24f, endX = left + 24f, durationMillis = 150L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_cardio_power").assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertDoesNotExist()

        // Return to MMP tab, then swipe right directly across the MMP chart canvas -> must return to Body & Thresholds
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertIsSelected()

        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performTouchInput {
            swipeRight(startX = left + 24f, endX = right - 24f, durationMillis = 150L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun athleteProfileContent_mmpCanvasTapTogglesAndLongPressDragScrubsWithoutPaging_TST_SET_140_2() {
        val mmpTabIndex = resolveFitnessHubTabs(
            enablePmcModel = true,
            enableCardioPowerDynamics = false,
            hasMmpBenchmarks = true
        ).indexOf(R.string.fitness_tab_mmp)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        latestWeightEntry = AthleteMetricEntry(1L, 1_790_000_000_000L, AthleteMetricType.WEIGHT_KG, 72.0),
                        enablePmcModel = true,
                        enableCardioPowerDynamics = false,
                        selectedMmpTimeWindow = MmpTimeWindow.LAST_42_DAYS,
                        selectedMmpBenchmarks = recentBenchmarks,
                        allTimeMmpBenchmarks = allTimeBenchmarks,
                        selectedMmpDensityGrid = longitudinalDensityGrid,
                        showMmpDensityHeatmap = true,
                        hasMmpBenchmarks = true
                    ),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    initialTab = mmpTabIndex
                )
            }
        }

        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertIsSelected()

        // 1. Short tap near right edge (~20m = 282 W) selects inspection readout; tapping same spot toggles it off
        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performTouchInput {
            click(Offset(right - 20f, centerY))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("athlete_mmp_scrub_readout")) and hasText("282 W", substring = true)
        ).assertIsDisplayed()

        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performTouchInput {
            click(Offset(right - 20f, centerY))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertDoesNotExist()

        // 2. Long-press near left plot edge (5s = 710 W) and drag horizontally to right plot edge (20m = 282 W):
        // must smoothly scrub duration values while staying anchored on the MMP tab (HorizontalPager MUST NOT slide)
        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performTouchInput {
            val startX = left + 52.dp.toPx()
            val endX = right - 20f
            down(Offset(startX, centerY))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 60L)
            val steps = 8
            for (step in 1..steps) {
                val fraction = step.toFloat() / steps.toFloat()
                val nextX = startX + (endX - startX) * fraction
                moveTo(Offset(nextX, centerY))
                advanceEventTime(16L)
            }
            up()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_scrub_readout").assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("athlete_mmp_scrub_readout")) and hasText("282 W", substring = true)
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("athlete_mmp_scrub_readout")) and hasText("20m", substring = true)
        ).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2826.2", "TST-UI-2825.2")
    fun testNonFiniteBenchmarkAndTimeSeriesValues_renderSafelyWithoutRoundToIntCrash_tstUi2825_2() {
        val nonFiniteBenchmarks = listOf(
            AthleteMmpBenchmark(5, Double.NaN, 1L, "Bad5s", 1_700_000_000_000L),
            AthleteMmpBenchmark(60, Double.POSITIVE_INFINITY, 2L, "Bad1m", 1_700_000_000_000L),
            AthleteMmpBenchmark(300, 320.0, 3L, "Valid5m", 1_700_000_000_000L)
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                androidx.compose.foundation.layout.Column {
                    AthleteMmpCurveCard(
                        selectedWindow = MmpTimeWindow.ALL_TIME,
                        selectedBenchmarks = nonFiniteBenchmarks,
                        allTimeBenchmarks = nonFiniteBenchmarks,
                        athleteWeightKg = 70.0,
                        enableCriticalPowerModel = true,
                        cpWatts = Double.NaN,
                        wPrimeKj = Double.POSITIVE_INFINITY,
                        onSelectWindow = {},
                        onBenchmarkClick = {}
                    )
                    AthleteMetricTimeSeriesChart(
                        points = listOf(
                            MetricPlotPoint(1_700_000_000_000L, Double.NaN),
                            MetricPlotPoint(1_700_086_400_000L, Double.POSITIVE_INFINITY),
                            MetricPlotPoint(1_700_172_800_000L, 280.0)
                        ),
                        metricType = PlotMetricType.FTP,
                        isImperial = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertIsDisplayed()
    }
}
