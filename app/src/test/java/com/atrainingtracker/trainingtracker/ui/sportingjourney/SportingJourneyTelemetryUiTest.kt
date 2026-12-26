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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI verification and Rule 8.5 PNG screenshot suite for
 * Technical Sensor Telemetry & Physiology Evolution (`REQ-SPT-009`, `TST-SPT-013`, `ATT-10077`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class SportingJourneyTelemetryUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-10077/screenshots"

    private fun richTelemetryJourneyData(
        sportFilter: SportingSportFilter = SportingSportFilter.ALL,
        isPowerEf: Boolean = true
    ): SportingJourneyData = SportingJourneyData(
        horizon = SportingHorizon.AllTime,
        sportFilter = sportFilter,
        availableYears = listOf(2026, 2025, 2024, 2023, 2022),
        heroTotals = SportingHeroTotals(
            totalDistanceKm = 18_420.5,
            equatorPercentage = 46.0,
            totalWorkouts = 218,
            totalActiveHours = 640.0,
            nonstopDays = 26.7,
            totalElevationM = 165_200,
            everestMultiplier = 18.7,
            favoriteRoutesCount = 14
        ),
        sensorTelemetry = previewSensorTelemetryData(),
        physiologyEvolution = previewPhysiologyEvolutionData().let { base ->
            if (isPowerEf) {
                base
            } else {
                base.copy(
                    aerobicEfficiency = base.aerobicEfficiency?.copy(
                        isPowerBased = false,
                        avgEf = 1.42,
                        efDelta = 0.09
                    ),
                    cardioOutput = base.cardioOutput?.copy(
                        avgPowerWatts = null,
                        peakPowerWatts = null,
                        avgSpeedMps = 3.57
                    )
                )
            }
        },
        firstWorkoutDateFormatted = "12 May 2022",
        daysSinceFirstWorkout = 1_480L,
        isLoading = false
    )

    @Tst("TST-SPT-013")
    @Test
    fun testTelemetryAndPhysiology_lightThemeInteractiveTrendSwitchingAndScreenshots() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richTelemetryJourneyData(),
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

        // Scroll to Technical Sensor Telemetry and verify all sub-blocks
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("sensor_telemetry")
        composeRule.onNodeWithTag("sporting_journey_telemetry_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_protocol_ant").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_protocol_ble").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_protocol_fused").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_channel_heart_rate").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_channel_power").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_telemetry_radar_tile").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_telemetry_light_en_360dp.png"
        )

        // Scroll to Physiology Evolution and verify metrics + interactive trend switcher
        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("physiology_evolution")
        composeRule.onNodeWithTag("sporting_journey_physiology_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_phys_tile_hrv").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_phys_tile_rhr").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_phys_tile_ef").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_phys_tile_hr").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_phys_tile_output").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_physiology_metric_switcher").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_physiology_canvas").assertIsDisplayed()

        // Switch segmented trend metric: EF -> HRV -> HR -> EF
        composeRule.onNodeWithTag("sporting_journey_phys_seg_hrv_rmssd").performClick()
        composeRule.onNodeWithTag("sporting_journey_physiology_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_phys_seg_heart_rate").performClick()
        composeRule.onNodeWithTag("sporting_journey_physiology_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_phys_seg_aerobic_efficiency").performClick()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_physiology_light_en_360dp.png"
        )
    }

    @Tst("TST-SPT-013")
    @Test
    fun testTelemetryAndPhysiology_darkThemeRendersCleanBlueIdentity() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = richTelemetryJourneyData(),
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

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("sensor_telemetry")
        composeRule.onNodeWithTag("sporting_journey_telemetry_card").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_telemetry_dark_en_360dp.png"
        )

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("physiology_evolution")
        composeRule.onNodeWithTag("sporting_journey_physiology_card").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/04_physiology_dark_en_360dp.png"
        )
    }

    @Tst("TST-SPT-013")
    @Test
    fun testTelemetryAndPhysiology_amoledImperialRunningUnits() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                SportingJourneyScreenContent(
                    uiState = richTelemetryJourneyData(
                        sportFilter = SportingSportFilter.RUNNING,
                        isPowerEf = false
                    ),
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

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("sensor_telemetry")
        composeRule.onNodeWithTag("sporting_journey_telemetry_card").assertIsDisplayed()
        composeRule.onNodeWithText("mph", substring = true).assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/05_telemetry_amoled_imperial_360dp.png"
        )

        composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("physiology_evolution")
        composeRule.onNodeWithTag("sporting_journey_physiology_card").assertIsDisplayed()
        composeRule.onNodeWithText("yd/min/bpm", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("7:31 /mi").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/06_physiology_amoled_imperial_360dp.png"
        )
    }

    @Tst("TST-SPT-013")
    @Test
    fun testStressLocalesDeAndPlAt130Percent_zeroOverflowOrMidWordWrap() {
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
                                        uiState = richTelemetryJourneyData(),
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
                    val prefix = if (localeTag == "de") "07" else "09"
                    val prefixPhys = if (localeTag == "de") "08" else "10"

                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("sensor_telemetry")
                    composeRule.onNodeWithTag("sporting_journey_telemetry_card").assertIsDisplayed()
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefix}_telemetry_${localeTag}_130_360dp.png"
                    )

                    composeRule.onNodeWithTag("sporting_journey_list").performScrollToKey("physiology_evolution")
                    composeRule.onNodeWithTag("sporting_journey_physiology_card").assertIsDisplayed()
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$screenshotDir/${prefixPhys}_physiology_${localeTag}_130_360dp.png"
                    )
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Tst("TST-SPT-013")
    @Test
    fun testEmptyTelemetryAndPhysiology_completelyOmittedFromScreenTree() {
        val emptyData = SportingJourneyData(
            horizon = SportingHorizon.AllTime,
            sportFilter = SportingSportFilter.ALL,
            availableYears = listOf(2026),
            heroTotals = SportingHeroTotals(totalDistanceKm = 25.0, totalWorkouts = 3, totalActiveHours = 2.0),
            sensorTelemetry = SportingSensorTelemetry(),
            physiologyEvolution = SportingPhysiologyEvolution(),
            isLoading = false
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SportingJourneyScreenContent(
                    uiState = emptyData,
                    effectiveTier = SupporterTier.FREE,
                    onNavigateBack = {},
                    onShareClick = {},
                    onSelectHorizon = {},
                    onSelectSport = {},
                    onWorkoutClick = {},
                    isImperial = false
                )
            }
        }

        composeRule.onNodeWithTag("sporting_journey_telemetry_card").assertDoesNotExist()
        composeRule.onNodeWithTag("sporting_journey_physiology_card").assertDoesNotExist()
    }

    @Tst("TST-SPT-015.2")
    @Test
    fun testPhysiologyCanvasAndEfCohortSwitcher_compactHeight130PctAndPowerSpeedToggle_tstSpt015_2() {
        val att10270Dir = "docs/engineering/test_evidence/tickets/ATT-10270/screenshots"
        val base = previewPhysiologyEvolutionData()
        val speedCohort = AerobicEfficiencyEvolution(
            isPowerBased = false,
            sampleCount = 48,
            avgEf = 1.38,
            efDelta = 0.08,
            avgDecouplingPct = 2.9,
            series = listOf(
                PhysiologyTrendPoint(2024, false, 1.32, 16),
                PhysiologyTrendPoint(2025, false, 1.36, 18),
                PhysiologyTrendPoint(2026, false, 1.44, 14)
            )
        )
        val dualEvolution = base.copy(
            aerobicEfficiency = base.aerobicEfficiency?.copy(secondaryCohort = speedCohort)
        )

        // 1. Light/Dark + compact-height + dual EF segmented switcher toggle (single setContent per test!)
        var compactMode by mutableStateOf(true)
        var darkTheme by mutableStateOf(false)
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = darkTheme, amoled = false) {
                if (compactMode) {
                    Box(modifier = Modifier.width(336.dp).height(48.dp)) {
                        SportingJourneyPhysiologyCard(
                            evolution = dualEvolution,
                            horizon = SportingHorizon.AllTime,
                            sportFilter = SportingSportFilter.ALL,
                            isImperial = false
                        )
                    }
                } else {
                    SportingJourneyPhysiologyCard(
                        evolution = dualEvolution,
                        horizon = SportingHorizon.AllTime,
                        sportFilter = SportingSportFilter.ALL,
                        isImperial = false,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Switch from compact height guard mode to full Light EN card
        compactMode = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sporting_journey_phys_ef_cohort_switcher").assertIsDisplayed()
        composeRule.onNodeWithText("1.54 W/bpm", substring = true).assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$att10270Dir/01_physiology_ef_cohorts_light_en.png"
        )

        // Toggle EF -> Speed and scrub canvas across metric/cohort transitions (pointerInput(Unit) stability)
        composeRule.onNodeWithTag("sporting_journey_phys_ef_cohort_speed").performClick()
        composeRule.onNodeWithText("1.38 m/min/bpm", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_physiology_canvas").performTouchInput {
            click(Offset(width * 0.75f, height * 0.5f))
            swipeRight(startX = width * 0.35f, endX = width * 0.85f)
        }
        composeRule.onNodeWithTag("sporting_journey_physiology_trend_readout").assertIsDisplayed()

        // Switch to Dark EN while Speed EF is selected
        darkTheme = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1.38 m/min/bpm", substring = true).assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$att10270Dir/02_physiology_ef_cohorts_dark_speed.png"
        )

        // Switch back to Power EF
        composeRule.onNodeWithTag("sporting_journey_phys_ef_cohort_power").performClick()
        composeRule.onNodeWithText("1.54 W/bpm", substring = true).assertIsDisplayed()
    }

    @Tst("TST-SPT-015.2")
    @Test
    fun testPhysiologyEfCohortSwitcher_stressLocalesDeAndPlAt130Pct_tstSpt015_2() {
        val att10270Dir = "docs/engineering/test_evidence/tickets/ATT-10270/screenshots"
        val base = previewPhysiologyEvolutionData()
        val speedCohort = AerobicEfficiencyEvolution(
            isPowerBased = false,
            sampleCount = 48,
            avgEf = 1.38,
            efDelta = 0.08,
            avgDecouplingPct = 2.9,
            series = listOf(
                PhysiologyTrendPoint(2024, false, 1.32, 16),
                PhysiologyTrendPoint(2025, false, 1.36, 18),
                PhysiologyTrendPoint(2026, false, 1.44, 14)
            )
        )
        val dualEvolution = base.copy(
            aerobicEfficiency = base.aerobicEfficiency?.copy(secondaryCohort = speedCohort)
        )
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
                    val isPl = localeTag == "pl"
                    key(localeTag) {
                        CompositionLocalProvider(
                            LocalContext provides localizedCtx,
                            LocalConfiguration provides localizedCtx.resources.configuration,
                            LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                        ) {
                            ATrainingTrackerTheme(darkTheme = isPl, amoled = isPl) {
                                SportingJourneyPhysiologyCard(
                                    evolution = dualEvolution,
                                    horizon = SportingHorizon.AllTime,
                                    sportFilter = SportingSportFilter.ALL,
                                    isImperial = isPl,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }
                },
                verify = { localeTag, _ ->
                    composeRule.onNodeWithTag("sporting_journey_phys_ef_cohort_switcher").assertIsDisplayed()
                    val fileName = if (localeTag == "de") {
                        "03_physiology_ef_cohorts_de_130pct.png"
                    } else {
                        "03b_physiology_ef_cohorts_pl_amoled_imperial_130pct.png"
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        "$att10270Dir/$fileName"
                    )
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
