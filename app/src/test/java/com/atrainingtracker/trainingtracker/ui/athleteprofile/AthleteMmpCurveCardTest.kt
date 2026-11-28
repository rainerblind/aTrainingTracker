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

import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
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

    @Test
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

        // Tab 0 (Body & Thresholds) must NOT host the MMP card; dedicated MMP tab must be present
        composeTestRule.onNodeWithTag("fitness_hub_tab_body").assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertDoesNotExist()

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

        // Tab 0 (Körper & Schwellen) stays uncluttered; German MMP tab is present and opens AthleteMmpCurveCard
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp")
            .performScrollTo()
            .assertTextEquals("Leistungskurve (MMP)")
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("athlete_mmp_curve_card").assertIsDisplayed()
    }

    @Test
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

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9721_athlete_mmp_card_preview.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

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
}
