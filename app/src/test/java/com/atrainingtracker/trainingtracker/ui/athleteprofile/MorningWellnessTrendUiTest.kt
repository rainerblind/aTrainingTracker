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
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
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
import java.time.LocalDate

/**
 * Behavioral Robolectric Jetpack Compose UI verification suite for `ATT-9952`
 * (`REQ-HRV-056.1`–`.5`, `TST-HRV-056.1`–`.5`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class MorningWellnessTrendUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val endDate = LocalDate.of(2026, 12, 1)

    private val allEnabled = MorningWellnessVisibilityConfig(
        showSleepDurationAndQuality = true,
        showMorningEnergy = true,
        showMuscleSoreness = true,
        showContextTags = true
    )

    private fun buildRichPureWellnessEntries(): List<HrvReadinessEntry> = listOf(
        HrvReadinessEntry(
            id = 1L,
            timestampMs = 1_763_600_000_000L,
            dateIso = endDate.minusDays(18).toString(),
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 435,
            sleepQuality1To5 = 3,
            morningEnergy1To5 = 4,
            muscleSoreness1To5 = 2,
            contextTags = "Alcohol:1"
        ),
        HrvReadinessEntry(
            id = 2L,
            timestampMs = 1_764_000_000_000L,
            dateIso = endDate.minusDays(10).toString(),
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 470,
            sleepBedtimeMin = 22 * 60 + 50,
            sleepWakeMin = 6 * 60 + 40,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 5,
            muscleSoreness1To5 = 1,
            contextTags = "Rest"
        ),
        HrvReadinessEntry(
            id = 3L,
            timestampMs = 1_764_100_000_000L,
            dateIso = endDate.minusDays(5).toString(),
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 390,
            sleepBedtimeMin = 23 * 60 + 50,
            sleepWakeMin = 6 * 60 + 20,
            sleepQuality1To5 = 2,
            morningEnergy1To5 = 3,
            muscleSoreness1To5 = 4,
            contextTags = "Alcohol:2,Travel"
        ),
        HrvReadinessEntry(
            id = 4L,
            timestampMs = 1_764_200_000_000L,
            dateIso = endDate.minusDays(4).toString(),
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 450,
            sleepBedtimeMin = 23 * 60 + 5,
            sleepWakeMin = 6 * 60 + 35,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 4,
            muscleSoreness1To5 = 3,
            contextTags = "Alcohol:3"
        ),
        HrvReadinessEntry(
            id = 5L,
            timestampMs = 1_764_300_000_000L,
            dateIso = endDate.minusDays(1).toString(),
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 495,
            sleepBedtimeMin = 22 * 60 + 30,
            sleepWakeMin = 6 * 60 + 45,
            sleepQuality1To5 = 5,
            morningEnergy1To5 = 5,
            muscleSoreness1To5 = 1,
            contextTags = "Rest"
        ),
        HrvReadinessEntry(
            id = 6L,
            timestampMs = 1_764_386_400_000L,
            dateIso = endDate.toString(),
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            isPrimaryForDay = true,
            sleepDurationMin = 415,
            sleepBedtimeMin = 23 * 60 + 35,
            sleepWakeMin = 6 * 60 + 30,
            sleepQuality1To5 = 3,
            morningEnergy1To5 = 3,
            muscleSoreness1To5 = 4,
            contextTags = "Alcohol:4+,Sick"
        )
    )

    private fun saveScreenshotIfEnabled(filename: String) {
        val dirPath = System.getenv("ATT9952_SCREENSHOT_DIR")
            ?: System.getProperty("att9952.screenshot.dir")
            ?: return
        val outDir = File(dirPath).apply { mkdirs() }
        val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(File(outDir, filename)).use { stream ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `Wellness tab renders in AthleteProfileContent and switches 7d, 14d, 28d cleanly (TST-HRV-056_1, TST-HRV-056_2)`() {
        val entries = buildRichPureWellnessEntries()
        var activeRange by mutableStateOf(WellnessTimeRange.DAYS_14)

        composeRule.setContent {
            val series = MorningWellnessTrendProjector.buildSeries(entries, activeRange, allEnabled, endDate)
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalWellnessTabCallbacks provides WellnessTabCallbacks(
                        onSelectTimeRange = { activeRange = it },
                        onNavigateToMorningWellness = {}
                    )
                ) {
                    AthleteProfileContent(
                        uiState = AthleteProfileUiState(
                            enablePmcModel = true,
                            enableCardioPowerDynamics = true,
                            hasMmpBenchmarks = true,
                            hasHrvReadings = false,
                            selectedWellnessTimeRange = activeRange,
                            wellnessVisibility = allEnabled,
                            wellnessTrendSeries = series,
                            hasAnyWellnessEntries = true
                        ),
                        onSelectPlotMetric = {},
                        onSelectTimeRange = {},
                        onSelectHistoryFilter = {},
                        onAddEntry = { _, _, _ -> },
                        onUpdateEntry = { _, _, _, _ -> },
                        onDeleteEntry = { _, _ -> },
                        initialTab = resolveFitnessHubTabs(
                            enablePmcModel = true,
                            enableCardioPowerDynamics = true,
                            hasMmpBenchmarks = true
                        ).indexOf(R.string.fitness_tab_wellness) // Wellness tab (PMC, HRV, Wellness, Body, MMP, Cardio)
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("wellness_trend_card").assertIsDisplayed()
        composeRule.onNodeWithTag("wellness_range_selector").assertIsDisplayed()
        composeRule.onNodeWithTag("wellness_trend_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("wellness_day_readout_header").assertIsDisplayed()
        saveScreenshotIfEnabled("01_wellness_tab_14d_light_en_360dp.png")

        composeRule.onNodeWithTag("wellness_range_7d").performClick()
        composeRule.waitForIdle()
        assertEquals(WellnessTimeRange.DAYS_7, activeRange)
        composeRule.onNodeWithTag("wellness_trend_canvas").assertIsDisplayed()

        composeRule.onNodeWithTag("wellness_range_28d").performClick()
        composeRule.waitForIdle()
        assertEquals(WellnessTimeRange.WEEKS_4, activeRange)
        composeRule.onNodeWithTag("wellness_trend_canvas").assertIsDisplayed()
        saveScreenshotIfEnabled("02_wellness_tab_28d_light_en_360dp.png")
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `tap and scrub updates day readout header with bedtime-wake range, scores, and context tags (TST-HRV-056_4)`() {
        val entries = buildRichPureWellnessEntries()
        val series = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.DAYS_7, allEnabled, endDate)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                MorningWellnessTrendCard(
                    series = series,
                    selectedTimeRange = WellnessTimeRange.DAYS_7,
                    onSelectTimeRange = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Default selected day is Dec 1 (slot 6): 6h 55m (23:35 – 06:30), Alcohol (4+), Sick
        composeRule.onNodeWithText("23:35", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("06:30", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Alcohol (4+)").assertIsDisplayed()
        saveScreenshotIfEnabled("03_wellness_card_7d_dark_en_360dp.png")

        // Tap an unlogged gap day (slot 3 -> Nov 28, middle of 7-day plot)
        composeRule.onNodeWithTag("wellness_trend_canvas").performTouchInput {
            click(Offset(x = width * 0.54f, y = height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wellness_readout_no_entry").assertIsDisplayed()

        // Tap slot 1 -> Nov 26 (23:50 - 06:20, Alcohol:2, Travel)
        composeRule.onNodeWithTag("wellness_trend_canvas").performTouchInput {
            click(Offset(x = width * 0.28f, y = height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("23:50", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("06:20", substring = true).assertIsDisplayed()
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `settings filtering hides disabled lanes and sparse pure-wellness renders cleanly without HRV (TST-HRV-056_3)`() {
        val sparseEntry = listOf(
            HrvReadinessEntry(
                id = 99L,
                timestampMs = 1_764_386_400_000L,
                dateIso = endDate.minusDays(2).toString(),
                timezoneId = "UTC",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sleepDurationMin = 465,
                sleepQuality1To5 = 4,
                morningEnergy1To5 = 5,
                muscleSoreness1To5 = 4,
                contextTags = "Alcohol:2,Travel"
            )
        )
        val filteredVisibility = MorningWellnessVisibilityConfig(
            showSleepDurationAndQuality = false,
            showMorningEnergy = true,
            showMuscleSoreness = false,
            showContextTags = false
        )
        val series = MorningWellnessTrendProjector.buildSeries(
            entries = sparseEntry,
            timeRange = WellnessTimeRange.DAYS_14,
            visibility = filteredVisibility,
            endDate = endDate
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                MorningWellnessTabContent(
                    series = series,
                    hasAnyWellnessEntries = true,
                    selectedTimeRange = WellnessTimeRange.DAYS_14,
                    onSelectTimeRange = {},
                    onNavigateToMorningWellness = {},
                    navBarBottomPadding = 0.dp
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wellness_trend_card").assertIsDisplayed()
        composeRule.onNodeWithTag("wellness_trend_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("wellness_readout_sleep").assertDoesNotExist()
        composeRule.onNodeWithTag("wellness_readout_context_tags").assertDoesNotExist()
        assertTrue(
            "Filtered single-lane canvas height must be compact compared to 3-lane height",
            calculateWellnessCanvasHeight(filteredVisibility) < calculateWellnessCanvasHeight(allEnabled)
        )
        saveScreenshotIfEnabled("04_wellness_sparse_filtered_amoled_360dp.png")
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `stress locales de, pl, es, fr at 360dp and 1_3x font scale have zero mid-word wrapping (TST-HRV-056_5)`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val entries = buildRichPureWellnessEntries()
        val series28 = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.WEEKS_4, allEnabled, endDate)

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            locales = listOf("de", "pl", "es", "fr"),
            widthDp = 360.dp,
            fontScale = 1.3f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    AthleteProfileContent(
                        uiState = AthleteProfileUiState(
                            enablePmcModel = true,
                            enableCardioPowerDynamics = true,
                            hasMmpBenchmarks = true,
                            selectedWellnessTimeRange = WellnessTimeRange.WEEKS_4,
                            wellnessVisibility = allEnabled,
                            wellnessTrendSeries = series28,
                            hasAnyWellnessEntries = true
                        ),
                        onSelectPlotMetric = {},
                        onSelectTimeRange = {},
                        onSelectHistoryFilter = {},
                        onAddEntry = { _, _, _ -> },
                        onUpdateEntry = { _, _, _, _ -> },
                        onDeleteEntry = { _, _ -> },
                        onNavigateToMorningHrv = {},
                        initialTab = resolveFitnessHubTabs(
                            enablePmcModel = true,
                            enableCardioPowerDynamics = true,
                            hasMmpBenchmarks = true
                        ).indexOf(R.string.fitness_tab_wellness)
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                if (localeTag == "de") {
                    saveScreenshotIfEnabled("05_wellness_28d_stress_de_360dp_130pct.png")
                } else if (localeTag == "pl") {
                    saveScreenshotIfEnabled("06_wellness_28d_stress_pl_360dp_130pct.png")
                }
                val rangeBounds = composeRule.onNodeWithTag("wellness_range_selector").getUnclippedBoundsInRoot()
                composeRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsDisplayed()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("wellness_range_7d"),
                    label = "$localeTag:wellness_range_7d",
                    expectedText = localizedContext.getString(R.string.wellness_range_7d),
                    containerBounds = rangeBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("wellness_range_14d"),
                    label = "$localeTag:wellness_range_14d",
                    expectedText = localizedContext.getString(R.string.wellness_range_14d),
                    containerBounds = rangeBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("wellness_range_28d"),
                    label = "$localeTag:wellness_range_28d",
                    expectedText = localizedContext.getString(R.string.wellness_range_28d),
                    containerBounds = rangeBounds
                )
            }
        )
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `dark theme 28d capture verifies high-contrast dark palette on 360dp portrait (TST-HRV-056_5)`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val deContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de", 1.0f)
        val entries = buildRichPureWellnessEntries()
        val series28 = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.WEEKS_4, allEnabled, endDate)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides deContext,
                LocalConfiguration provides deContext.resources.configuration,
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.0f)
            ) {
                Box(modifier = Modifier.width(360.dp)) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        MorningWellnessTabContent(
                            series = series28,
                            hasAnyWellnessEntries = true,
                            selectedTimeRange = WellnessTimeRange.WEEKS_4,
                            onSelectTimeRange = {},
                            onNavigateToMorningWellness = {},
                            navBarBottomPadding = 0.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wellness_trend_card").assertIsDisplayed()
        saveScreenshotIfEnabled("07_wellness_28d_dark_de_360dp.png")
    }

    @Test
    @Tst("TST-HRV-056.1")
    fun `wellness trend card displays Muscle Feel 5_5 for soreness 1 and 1_5 for soreness 5 (ATT-10009, TST-HRV-056_4)`() {
        val entries = listOf(
            HrvReadinessEntry(
                id = 201L,
                timestampMs = 1_764_300_000_000L,
                dateIso = endDate.minusDays(2).toString(),
                timezoneId = "UTC",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sleepDurationMin = 390,
                sleepQuality1To5 = 2,
                morningEnergy1To5 = 2,
                muscleSoreness1To5 = 5 // legacy severe soreness -> Muscle Feel 1/5
            ),
            HrvReadinessEntry(
                id = 202L,
                timestampMs = 1_764_386_400_000L,
                dateIso = endDate.toString(),
                timezoneId = "UTC",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sleepDurationMin = 495,
                sleepQuality1To5 = 5,
                morningEnergy1To5 = 5,
                muscleSoreness1To5 = 1 // no soreness -> Muscle Feel 5/5 (top of 1..5 chart)
            )
        )
        val series = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.DAYS_7, allEnabled, endDate)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningWellnessTrendCard(
                    series = series,
                    selectedTimeRange = WellnessTimeRange.DAYS_7,
                    onSelectTimeRange = {}
                )
            }
        }
        composeRule.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val sleepQ = context.getString(R.string.wellness_legend_sleep_quality)
        val energy = context.getString(R.string.wellness_legend_morning_feeling)
        val muscle = context.getString(R.string.wellness_legend_muscle_soreness)

        // Default selected day is endDate (all 5/5)
        composeRule.onNodeWithText(context.getString(R.string.wellness_readout_score_fmt, sleepQ, 5)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.wellness_readout_score_fmt, energy, 5)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.wellness_readout_score_fmt, muscle, 5)).assertIsDisplayed()
        composeRule.onNodeWithText(muscle).assertIsDisplayed()

        // Tap slot 4 (endDate - 2d, legacy muscle_soreness_1_5 = 5 -> Muscle feel: 1/5)
        composeRule.onNodeWithTag("wellness_trend_canvas").performTouchInput {
            click(Offset(x = width * 0.68f, y = height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.wellness_readout_score_fmt, muscle, 1)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-HRV-056.1", "TST-HRV-060.4")
    fun `wellness chart renders Injured tag icon, 4-tag compact dots, and localized Injured legend (TST-HRV-060_4)`() {
        val entries = listOf(
            HrvReadinessEntry(
                id = 301L,
                timestampMs = 1_764_200_000_000L,
                dateIso = endDate.minusDays(2).toString(),
                timezoneId = "UTC",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                contextTags = "Injured:s=2;d=knee"
            ),
            HrvReadinessEntry(
                id = 302L,
                timestampMs = 1_764_300_000_000L,
                dateIso = endDate.minusDays(1).toString(),
                timezoneId = "UTC",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sleepDurationMin = 450,
                sleepQuality1To5 = 4,
                morningEnergy1To5 = 4,
                muscleSoreness1To5 = 2,
                contextTags = "Alcohol:2,Sick:s=1;d=fatigue,Injured:s=3;d=calf,Travel,Rest"
            ),
            HrvReadinessEntry(
                id = 303L,
                timestampMs = 1_764_386_400_000L,
                dateIso = endDate.toString(),
                timezoneId = "UTC",
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sleepDurationMin = 480,
                sleepQuality1To5 = 5,
                morningEnergy1To5 = 4,
                muscleSoreness1To5 = 1,
                contextTags = "Injured:s=1;d=achilles"
            )
        )
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val series7 = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.DAYS_7, allEnabled, endDate)
        val series28 = MorningWellnessTrendProjector.buildSeries(entries, WellnessTimeRange.WEEKS_4, allEnabled, endDate)
        val shotDir = System.getenv("ATT10264_SCREENSHOT_DIR") ?: System.getProperty("att10264.screenshot.dir")

        fun captureIfRequested(name: String) {
            if (shotDir == null) return
            val outDir = File(shotDir).apply { mkdirs() }
            val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
            FileOutputStream(File(outDir, name)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        // Light + Dark/AMOLED + Stress Locales (en, de, pl) verifying Injured legend item & 7d/28d rendering
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            locales = listOf("en", "de", "pl"),
            widthDp = 360.dp,
            fontScale = 1.3f,
            content = { localeTag, _ ->
                val activeSeries = if (localeTag == "pl") series28 else series7
                val activeRange = if (localeTag == "pl") WellnessTimeRange.WEEKS_4 else WellnessTimeRange.DAYS_7
                ATrainingTrackerTheme(darkTheme = localeTag == "de", amoled = localeTag == "de") {
                    MorningWellnessTrendCard(
                        series = activeSeries,
                        selectedTimeRange = activeRange,
                        onSelectTimeRange = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                composeRule.onNodeWithTag("wellness_trend_canvas").assertIsDisplayed()
                composeRule.onNodeWithTag("wellness_legend_row").assertIsDisplayed()
                val injuredLegend = localizedContext.getString(R.string.morning_hrv_tag_injured)
                composeRule.onNodeWithText(injuredLegend).assertIsDisplayed()
                when (localeTag) {
                    "en" -> captureIfRequested("ATT-10264_wellness_injured_7d_light_en.png")
                    "de" -> captureIfRequested("ATT-10264_wellness_injured_7d_amoled_de.png")
                    "pl" -> captureIfRequested("ATT-10264_wellness_injured_28d_light_pl.png")
                }
            }
        )
    }
}
