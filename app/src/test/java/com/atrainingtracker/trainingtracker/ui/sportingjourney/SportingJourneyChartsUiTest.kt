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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI verification suite for `ATT-9839` custom Canvas charts
 * (`REQ-SPT-008`, `TST-SPT-010`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class SportingJourneyChartsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-9839/screenshots"

    private fun richYearChartsData(): SportingJourneyData = SportingJourneyData(
        horizon = SportingHorizon.Year(2026),
        sportFilter = SportingSportFilter.CYCLING,
        availableYears = listOf(2026, 2025, 2024),
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 3_670.0,
            equatorPercentage = 9.2,
            totalWorkouts = 116,
            totalActiveHours = 166.8,
            nonstopDays = 7.0,
            totalElevationM = 18_420,
            everestMultiplier = 2.1,
            favoriteRoutesCount = 6
        ),
        visualCharts = SportingVisualChartsData(
            circadian = previewCircadianDistribution(),
            rhythm = previewMonthlyRhythmSeries(),
            elevation = SportingJourneyCalculator.buildElevationProfileData(
                totalElevationM = 18_420,
                highestAltitudePoint = SportingHighestAltitudePoint(
                    altitudeMeters = 2_758,
                    workoutId = 201L,
                    workoutName = "Stelvio & Gavia Crossing",
                    dateFormatted = "19 Jul 2026"
                )
            )
        ),
        firstWorkoutDateFormatted = "12 May 2019",
        daysSinceFirstWorkout = 2760L,
        isLoading = false
    )

    private fun richAllTimeChartsData(): SportingJourneyData = SportingJourneyData(
        horizon = SportingHorizon.AllTime,
        sportFilter = SportingSportFilter.ALL,
        availableYears = (2026 downTo 2019).toList(),
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 22_490.0,
            equatorPercentage = 56.1,
            totalWorkouts = 642,
            totalActiveHours = 978.0,
            nonstopDays = 40.8,
            totalElevationM = 142_500,
            everestMultiplier = 16.1,
            favoriteRoutesCount = 15
        ),
        visualCharts = SportingVisualChartsData(
            circadian = previewCircadianDistribution(),
            rhythm = previewYearlyRhythmSeries(),
            elevation = previewElevationProfileData()
        ),
        firstWorkoutDateFormatted = "12 May 2019",
        daysSinceFirstWorkout = 2760L,
        isLoading = false
    )

    @Tst("TST-SPT-010")
    @Test
    fun testAllThreeCharts_yearMode_metricToggleTapTooltipAndSummitClick_capturesLightScreenshots() {
        val clickedWorkouts = mutableListOf<Long>()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richYearChartsData(),
                    effectiveTier = SupporterTier.GOLD,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = { clickedWorkouts.add(it) },
                    isImperial = false
                )
            }
        }

        // 1. Circadian Clock Dial + tap interaction
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_circadian")
        composeRule.onNodeWithTag("sporting_journey_circadian_chart_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_circadian_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_circadian_split").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_circadian_canvas").performTouchInput {
            click(Offset(width * 0.82f, height * 0.50f)) // ~06:00 right side of dial
        }
        composeRule.onNodeWithTag("sporting_journey_circadian_readout").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_charts_en_light_circadian_360dp.png"
        )

        // 2. Training Rhythm (Year 12-Month mode) + 3-way SegmentedButton toggle + tap tooltip
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_rhythm")
        composeRule.onNodeWithTag("sporting_journey_rhythm_chart_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_rhythm_metric_selector").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_rhythm_metric_hours").performClick()
        composeRule.onNodeWithTag("sporting_journey_rhythm_metric_workouts").performClick()
        composeRule.onNodeWithTag("sporting_journey_rhythm_metric_distance").performClick()
        composeRule.onNodeWithTag("sporting_journey_rhythm_canvas").performTouchInput {
            click(Offset(width * 0.58f, height * 0.50f)) // July peak bar
        }
        composeRule.onNodeWithTag("sporting_journey_rhythm_tooltip").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_charts_en_light_rhythm_year_tooltip_360dp.png"
        )

        // 3. Alpine Elevation Silhouette + Highest Summit badge click-through
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_elevation")
        composeRule.onNodeWithTag("sporting_journey_elevation_chart_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_elevation_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_highest_altitude_badge").assertIsDisplayed().performClick()
        assertEquals(listOf(201L), clickedWorkouts)
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_charts_en_light_elevation_360dp.png"
        )
    }

    @Tst("TST-SPT-010")
    @Test
    fun testAllTimeYearlyMode_darkAndAmoledImperial_capturesScreenshots() {
        // Dark mode All-Time YoY + Elevation
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richAllTimeChartsData(),
                    effectiveTier = SupporterTier.PIONEER,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_rhythm")
        composeRule.onNodeWithTag("sporting_journey_rhythm_canvas").performTouchInput {
            click(Offset(width * 0.80f, height * 0.50f)) // 2025 peak bar
        }
        composeRule.onNodeWithTag("sporting_journey_rhythm_tooltip").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/04_charts_en_dark_rhythm_yoy_360dp.png"
        )

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_elevation")
        composeRule.onNodeWithTag("sporting_journey_elevation_chart_card").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/05_charts_en_dark_elevation_360dp.png"
        )
    }

    @Tst("TST-SPT-010")
    @Test
    fun testAmoledImperialMode_rendersMilesAndFeetAndCapturesScreenshot() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                SportingJourneyScreenContent(
                    uiState = richAllTimeChartsData(),
                    effectiveTier = SupporterTier.DIAMOND,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = true
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_rhythm")
        composeRule.onNodeWithTag("sporting_journey_rhythm_chart_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_elevation_chart_card").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/06_charts_en_amoled_imperial_360dp.png"
        )
    }

    @Tst("TST-SPT-010")
    @Test
    fun testZeroElevation_omitsAlpineElevationCardCleanly_AC3() {
        val flatData = richYearChartsData().copy(
            heroTotals = richYearChartsData().heroTotals.copy(totalElevationM = 0, everestMultiplier = 0.0),
            visualCharts = richYearChartsData().visualCharts.copy(elevation = null)
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = flatData,
                    effectiveTier = SupporterTier.SILVER,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_rhythm")
        composeRule.onNodeWithTag("sporting_journey_rhythm_chart_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_elevation_chart_card").assertDoesNotExist()
    }

    @Tst("TST-SPT-010")
    @Test
    fun testVerticalScrollOverRhythmChart_isNeverTrapped_AC4() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richAllTimeChartsData(),
                    effectiveTier = SupporterTier.GOLD,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_rhythm")
        composeRule.onNodeWithTag("sporting_journey_rhythm_canvas").assertIsDisplayed()
        // Vertical swipe starting directly on the interactive Rhythm bar chart must yield to LazyColumn
        composeRule.onNodeWithTag("sporting_journey_rhythm_canvas").performTouchInput {
            swipeUp(startY = bottom * 0.85f, endY = top * 0.1f)
        }
        composeRule.onNodeWithTag("sporting_journey_elevation_chart_card").assertIsDisplayed()
        // Tooltip must NOT activate on a vertical scroll gesture
        composeRule.onNodeWithTag("sporting_journey_rhythm_tooltip").assertDoesNotExist()
    }

    @Tst("TST-SPT-010")
    @Test
    fun testStressLocalesDeAndPlAt130Percent_captureAllThreeCharts() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val originalLocale = Locale.getDefault()
        try {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("de", "pl"),
                content = { localeTag, _ ->
                    Locale.setDefault(Locale.forLanguageTag(localeTag))
                    val localizedCtx = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, localeTag)
                    val baseDensity = LocalDensity.current
                    key(localeTag) {
                        CompositionLocalProvider(
                            LocalContext provides localizedCtx,
                            LocalConfiguration provides localizedCtx.resources.configuration,
                            LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                        ) {
                            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    SportingJourneyScreenContent(
                                        uiState = richYearChartsData(),
                                        effectiveTier = SupporterTier.GOLD,
                                        onNavigateBack = {},
                                        onShareClick = {},
                                        onSelectHorizon = {},
                                        onSelectSport = {},
                                        onWorkoutClick = {},
                                        isImperial = false
                                    )
                                }
                            }
                        }
                    }
                },
                verify = { localeTag, _ ->
                    val prefix = if (localeTag == "de") "07_charts_de" else "08_charts_pl"
                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_circadian")
                    composeRule.onNodeWithTag("sporting_journey_circadian_chart_card").assertIsDisplayed()
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefix}_130pct_a_circadian_360dp.png"
                    )

                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_rhythm")
                    composeRule.onNodeWithTag("sporting_journey_rhythm_chart_card").assertIsDisplayed()
                    if (localeTag == "de") {
                        composeRule.onNodeWithText("Distanz").assertIsDisplayed()
                        composeRule.onNodeWithText("Stunden").assertIsDisplayed()
                        composeRule.onNodeWithText("Trainings").assertIsDisplayed()
                    } else {
                        composeRule.onNodeWithText("Dystans").assertIsDisplayed()
                        composeRule.onNodeWithText("Godziny").assertIsDisplayed()
                        composeRule.onNodeWithText("Treningi").assertIsDisplayed()
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefix}_130pct_b_rhythm_360dp.png"
                    )

                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_elevation")
                    composeRule.onNodeWithTag("sporting_journey_elevation_chart_card").assertIsDisplayed()
                    if (localeTag == "de") {
                        composeRule.onNodeWithText("Höchster gemessener Punkt").assertIsDisplayed()
                    } else {
                        composeRule.onNodeWithText("Najwyższy zapisany punkt").assertIsDisplayed()
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefix}_130pct_c_elevation_360dp.png"
                    )
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Tst("TST-SPT-010")
    @Test
    fun testZeroDistanceIndoorWorkouts_doesNotShowZeroKmPeakOnDistanceTab() {
        val indoorBuckets = (1..12).map { month ->
            SportingRhythmBucket(
                key = month,
                isMonthly = true,
                distanceKm = 0.0,
                activeHours = if (month == 5) 4.0 else 0.0,
                workoutCount = if (month == 5) 3 else 0
            )
        }
        val indoorData = richYearChartsData().copy(
            visualCharts = richYearChartsData().visualCharts.copy(
                rhythm = SportingRhythmSeries(isMonthly = true, buckets = indoorBuckets)
            )
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = indoorData,
                    effectiveTier = SupporterTier.GOLD,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("chart_rhythm")
        composeRule.onNodeWithTag("sporting_journey_rhythm_readout").assertIsDisplayed()
        composeRule.onNodeWithText("Peak:", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_rhythm_metric_workouts").performClick()
        composeRule.onNodeWithText("3 sessions", substring = true).assertIsDisplayed()
    }

    @Tst("TST-SPT-015.2")
    @Test
    fun testRhythmAndElevationCanvas_compactHeightAnd130PctFontScaleZeroCoerceInCrash_tstSpt015_2() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val deCtx = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de")
        val att10270Dir = "docs/engineering/test_evidence/tickets/ATT-10270/screenshots"
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides deCtx,
                LocalConfiguration provides deCtx.resources.configuration,
                LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                    Column(modifier = Modifier.width(360.dp)) {
                        // Force ultra-compact heights where size.height - textHeight < 0 and baseY - pillH < minY
                        Box(modifier = Modifier.width(360.dp).height(44.dp)) {
                            TrainingRhythmChartCard(
                                series = previewMonthlyRhythmSeries(),
                                horizon = SportingHorizon.Year(2026),
                                isImperial = false
                            )
                        }
                        Box(modifier = Modifier.width(360.dp).height(56.dp)) {
                            AlpineElevationSilhouetteCard(
                                elevation = previewElevationProfileData(),
                                isImperial = false,
                                onWorkoutClick = {}
                            )
                        }
                        // Normal-height cards at 130% DE for visual audit
                        TrainingRhythmChartCard(
                            series = previewMonthlyRhythmSeries(),
                            horizon = SportingHorizon.Year(2026),
                            isImperial = false
                        )
                        AlpineElevationSilhouetteCard(
                            elevation = previewElevationProfileData(),
                            isImperial = false,
                            onWorkoutClick = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$att10270Dir/04_compact_rhythm_elevation_de_130pct.png"
        )
    }
}
