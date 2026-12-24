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

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.atrainingtracker.trainingtracker.physiology.AcwrZone
import com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint
import com.atrainingtracker.trainingtracker.physiology.PmcSummaryResult
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.TsbReadinessZone
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.dialogs.PmcAcwrInfoSheetBody
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp

/**
 * Behavioral Compose UI & Rule 8.5 Light/Dark visual verification tests for
 * [PerformanceManagementChartCard] and [PerformanceManagementChartCanvas] (`REQ-UI-2791`, `TST-UI-2791`).
 */
// Linked test specs: TST-UI-2791, TST-UI-2791.2, TST-UI-2791.3, TST-UI-2792, TST-UI-2792.1, TST-UI-2792.3, TST-UI-2814, TST-UI-2814.1, TST-UI-2814.2, TST-UI-2814.3, TST-UI-2814.4
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "de-rDE-w800dp-h1200dp-xhdpi")
class PerformanceManagementChartCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun pixel10SampleSummary(): PmcSummaryResult = PmcSummaryResult(
        dailyPoints = emptyList(),
        currentCtl = 7.0,
        currentAtl = 22.7,
        currentTsb = -13.4,
        currentAcwr = 3.26,
        currentRampRate7d = 4.2,
        currentTsbZone = TsbReadinessZone.OPTIMAL_OVERLOAD,
        currentAcwrZone = AcwrZone.DANGER_ZONE,
        isAggressiveRampUp = false
    )

    private fun pixel10ZeroCtlNegativeTsbPoints(): List<PmcDailyPoint> {
        val startMs = 1_787_443_200_000L
        val dayMs = 86_400_000L
        val startEpochDay = startMs / dayMs
        return List(90) { day ->
            val ts = startMs + day * dayMs
            val (tss, ctl, atl) = when {
                day < 50 -> Triple(0.0, 0.0, 0.0)
                day == 50 -> Triple(150.0, 3.6, 21.4)
                day < 80 -> {
                    val k = day - 50
                    Triple(0.0, 3.6 * exp(-k / 42.0), 21.4 * exp(-k / 7.0))
                }
                else -> {
                    val k = day - 80
                    Triple(40.0, 2.0 + k * 0.55, 3.0 + k * 2.1)
                }
            }
            val tsb = ctl - atl
            val acwr = if (ctl > 0.0) atl / ctl else null
            PmcDailyPoint(
                dayEpochIndex = startEpochDay + day,
                dayStartTimestampMs = ts,
                dailyTss = tss,
                ctl = ctl,
                atl = atl,
                tsb = tsb,
                acwr = acwr,
                rampRate7d = 0.0,
                tsbZone = TsbReadinessZone.OPTIMAL_OVERLOAD,
                acwrZone = if (acwr != null && acwr > 1.5) AcwrZone.DANGER_ZONE else null,
                isAggressiveRampUp = false
            )
        }
    }

    @Test
    fun testGerman360dpViewport_optimalerAufbauUnclippedSwatchesLegendAndUniformRowHeights_tstUi2791_2() {
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(360.dp).padding(16.dp)) {
                        PerformanceManagementChartCard(
                            pmcSummary = pixel10SampleSummary(),
                            pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints(),
                            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                        )
                    }
                }
            }
        }

        // 1. Optimaler Aufbau & all 3 Row 1 curve headers render completely without ellipsis truncation
        val readinessNode = composeTestRule.onNodeWithTag("pmc_tsb_readiness_text", useUnmergedTree = true)
        readinessNode.assertIsDisplayed()
        readinessNode.assertTextEquals("Optimaler Aufbau")

        for (tag in listOf("pmc_tsb_readiness_text", "pmc_label_ctl", "pmc_label_atl", "pmc_label_tsb")) {
            val layoutResults = mutableListOf<TextLayoutResult>()
            composeTestRule.onNodeWithTag(tag, useUnmergedTree = true)
                .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layoutResults)
            assertTrue("Expected TextLayoutResult for $tag", layoutResults.isNotEmpty())
            val lr = layoutResults.first()
            assertFalse(
                "Text '$tag' must NOT ellipsize on 360dp DE viewport (lines=${lr.lineCount}, size=${lr.size})",
                lr.isLineEllipsized(lr.lineCount - 1)
            )
            assertFalse(
                "Text '$tag' must NOT clip vertically on 360dp DE viewport (lines=${lr.lineCount}, size=${lr.size})",
                lr.didOverflowHeight
            )
        }

        // 2. Thick top-only accent bars are removed (ATT-9558); compact 3-curve legend & Row 1 cards remain displayed
        for (swatchTag in listOf("pmc_swatch_ctl", "pmc_swatch_atl", "pmc_swatch_tsb")) {
            composeTestRule.onNodeWithTag(swatchTag, useUnmergedTree = true).assertDoesNotExist()
        }
        composeTestRule.onNodeWithTag("pmc_card_ctl", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("pmc_card_atl", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("pmc_card_tsb", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("pmc_chart_legend", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("pmc_legend_ctl", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("pmc_legend_atl", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("pmc_legend_tsb", useUnmergedTree = true).assertIsDisplayed()

        // 3. Uniform equal heights across Row 1 (IntrinsicSize.Min + fillMaxHeight)
        val ctlHeight = composeTestRule.onNodeWithTag("pmc_card_ctl", useUnmergedTree = true).getUnclippedBoundsInRoot().height
        val atlHeight = composeTestRule.onNodeWithTag("pmc_card_atl", useUnmergedTree = true).getUnclippedBoundsInRoot().height
        val tsbHeight = composeTestRule.onNodeWithTag("pmc_card_tsb", useUnmergedTree = true).getUnclippedBoundsInRoot().height
        assertTrue("Row 1 card heights must align (ctl=$ctlHeight, atl=$atlHeight, tsb=$tsbHeight)", abs(ctlHeight.value - tsbHeight.value) < 1f && abs(atlHeight.value - tsbHeight.value) < 1f)

        // 4. ACWR uses currentLocale (de-DE -> comma separator "3,26")
        composeTestRule.onNodeWithTag("pmc_acwr_value_text", useUnmergedTree = true).assertTextEquals("3,26")
    }

    @Test
    fun testAcwrFormatting_respectsCurrentLocaleOverrideIndependentOfJvmDefault_tstUi2791_2() {
        val origDefault = Locale.getDefault()
        try {
            // Set JVM default to GERMANY, but provide en-US via LocalConfiguration -> ACWR must use dot "3.26"
            Locale.setDefault(Locale.GERMANY)
            composeTestRule.setContent {
                val baseConfig = LocalConfiguration.current
                val usConfig = Configuration(baseConfig).apply { setLocale(Locale.US) }
                CompositionLocalProvider(LocalConfiguration provides usConfig) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(360.dp).padding(16.dp)) {
                            PerformanceManagementChartCard(
                                pmcSummary = pixel10SampleSummary(),
                                pmcPlotPoints = emptyList(),
                                selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                            )
                        }
                    }
                }
            }
            composeTestRule.onNodeWithTag("pmc_acwr_value_text", useUnmergedTree = true).assertTextEquals("3.26")
            composeTestRule.onNodeWithText("Noch keine Trainingsbelastungsdaten vorhanden.").assertIsDisplayed()
        } finally {
            Locale.setDefault(origDefault)
        }
    }

    @Test
    fun testCapturePmcChartLightAndDarkComparisonPng_tstUi2791_3() {
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                Row(
                    modifier = Modifier
                        .testTag("pmc_light_dark_comparison")
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Light (360dp DE)")
                                PerformanceManagementChartCard(
                                    pmcSummary = pixel10SampleSummary(),
                                    pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints(),
                                    selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                                )
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Dark AMOLED (360dp DE)")
                                PerformanceManagementChartCard(
                                    pmcSummary = pixel10SampleSummary(),
                                    pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints(),
                                    selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                                )
                            }
                        }
                    }
                }
            }
        }

        val bitmap = composeTestRule
            .onNodeWithTag("pmc_light_dark_comparison")
            .captureToImage()
            .asAndroidBitmap()

        assertTrue("Captured PMC screenshot must have positive dimensions", bitmap.width > 100 && bitmap.height > 100)

        val outDir = File("/tmp/att9357_verify")
        outDir.mkdirs()
        val outFile = File(outDir, "ATT-9357_pmc_chart_light_dark.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Screenshot PNG must be written and non-empty", outFile.exists() && outFile.length() > 1024L)
    }

    @Test
    fun testAcwrBuildingBaseHint_shownNeutrallyWhenLowCtlAndOmittedWhenEmpty_tstUi2792_1() {
        val lowCtlSummary = pixel10SampleSummary().copy(
            currentCtl = 7.0,
            currentAtl = 22.7,
            currentAcwr = null,
            currentAcwrZone = null
        )
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(360.dp).padding(16.dp)) {
                        PerformanceManagementChartCard(
                            pmcSummary = lowCtlSummary,
                            pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints(),
                            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                        )
                    }
                }
            }
        }

        // Low-CTL with populated plot points displays "—" + unclipped localized "Aufbauphase" (no Risikobereich!)
        composeTestRule.onNodeWithTag("pmc_acwr_value_text", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("—")
        val zoneNode = composeTestRule.onNodeWithTag("pmc_acwr_zone_text", useUnmergedTree = true)
        zoneNode.assertIsDisplayed()
        zoneNode.assertTextEquals("Aufbauphase")

        val layoutResults = mutableListOf<TextLayoutResult>()
        zoneNode.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layoutResults)
        assertTrue("Expected TextLayoutResult for pmc_acwr_zone_text", layoutResults.isNotEmpty())
        val lr = layoutResults.first()
        assertFalse("Building base badge must not ellipsize", lr.isLineEllipsized(lr.lineCount - 1))
        assertFalse("Building base badge must not clip vertically", lr.didOverflowHeight)
        composeTestRule.onNodeWithText("Risikobereich").assertDoesNotExist()
    }

    @Test
    fun testAcwrBuildingBaseHint_omittedWhenPmcHistoryCompletelyEmpty_tstUi2792_1() {
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(360.dp).padding(16.dp)) {
                        PerformanceManagementChartCard(
                            pmcSummary = PmcSummaryResult(),
                            pmcPlotPoints = emptyList(),
                            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("pmc_acwr_value_text", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("—")
        composeTestRule.onNodeWithTag("pmc_acwr_zone_text", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun testCapturePmcBuildingBaseLightAndDarkComparisonPng_tstUi2792_3() {
        val lowCtlSummary = pixel10SampleSummary().copy(
            currentCtl = 7.0,
            currentAtl = 22.7,
            currentAcwr = null,
            currentAcwrZone = null
        )
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                Row(
                    modifier = Modifier
                        .testTag("pmc_building_base_light_dark")
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Light — Building Base (360dp DE)")
                                PerformanceManagementChartCard(
                                    pmcSummary = lowCtlSummary,
                                    pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints(),
                                    selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                                )
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Dark AMOLED — Building Base (360dp DE)")
                                PerformanceManagementChartCard(
                                    pmcSummary = lowCtlSummary,
                                    pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints(),
                                    selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                                )
                            }
                        }
                    }
                }
            }
        }

        val bitmap = composeTestRule
            .onNodeWithTag("pmc_building_base_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        assertTrue("Captured building-base PMC PNG must have positive dimensions", bitmap.width > 100 && bitmap.height > 100)

        val outDir = File("/tmp/att9360_verify")
        outDir.mkdirs()
        val outFile = File(outDir, "ATT-9360_pmc_building_base_light_dark.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Building-base PNG must be written and non-empty", outFile.exists() && outFile.length() > 1024L)
    }

    private fun verifyUniformColoredBordersWithoutTopAccentBar(darkMode: Boolean) {
        fun colorDistance(a: Int, b: Int): Int {
            val dr = android.graphics.Color.red(a) - android.graphics.Color.red(b)
            val dg = android.graphics.Color.green(a) - android.graphics.Color.green(b)
            val db = android.graphics.Color.blue(a) - android.graphics.Color.blue(b)
            return abs(dr) + abs(dg) + abs(db)
        }

        fun assertUniformColoredBorderAndNoThickTopBar(cardTag: String, expectedCurveArgb: Int) {
            val bmp = composeTestRule
                .onNodeWithTag(cardTag, useUnmergedTree = true)
                .captureToImage()
                .asAndroidBitmap()
            val midX = bmp.width / 2
            val midY = bmp.height / 2
            val topEdge = bmp.getPixel(midX, 1)
            val bottomEdge = bmp.getPixel(midX, bmp.height - 2)
            val leftEdge = bmp.getPixel(1, midY)
            val rightEdge = bmp.getPixel(bmp.width - 2, midY)
            // 1.5dp border at xhdpi (2px/dp) = 3px -> pixel at y=6 is inside the card background (not a thick 3dp+ top bar)
            val belowTopBorder = bmp.getPixel(midX, 6)
            val aboveBottomBorder = bmp.getPixel(midX, bmp.height - 7)

            assertTrue(
                "$cardTag top and bottom border edges must match uniformly (top=${Integer.toHexString(topEdge)}, bottom=${Integer.toHexString(bottomEdge)})",
                colorDistance(topEdge, bottomEdge) <= 18
            )
            assertTrue(
                "$cardTag left and right border edges must match top border uniformly",
                colorDistance(topEdge, leftEdge) <= 18 && colorDistance(topEdge, rightEdge) <= 18
            )
            assertTrue(
                "$cardTag must NOT have a thick top-only bar extending into interior (y=6 should match bottom interior)",
                colorDistance(belowTopBorder, aboveBottomBorder) <= 18
            )
            assertTrue(
                "$cardTag border must visibly differ from its interior background",
                colorDistance(topEdge, belowTopBorder) >= 40
            )
            assertTrue(
                "$cardTag border must stay anchored to its curve color",
                colorDistance(topEdge, expectedCurveArgb) < colorDistance(belowTopBorder, expectedCurveArgb)
            )
        }

        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                ATrainingTrackerTheme(darkTheme = darkMode, amoled = darkMode) {
                    Surface(modifier = Modifier.width(360.dp).padding(16.dp)) {
                        PerformanceManagementChartCard(
                            pmcSummary = pixel10SampleSummary(),
                            pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints(),
                            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                        )
                    }
                }
            }
        }

        assertUniformColoredBorderAndNoThickTopBar("pmc_card_ctl", TTColor.PmcCtlBlue.toArgb())
        assertUniformColoredBorderAndNoThickTopBar("pmc_card_atl", TTColor.PmcAtlMagenta.toArgb())
        assertUniformColoredBorderAndNoThickTopBar("pmc_card_tsb", TTColor.PmcTsbAmber.toArgb())

        // Row 2 ACWR border must remain visually distinct from Row 1 CTL blue border
        val ctlBmp = composeTestRule.onNodeWithTag("pmc_card_ctl", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        val acwrBmp = composeTestRule.onNodeWithTag("pmc_card_acwr", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        val ctlBorder = ctlBmp.getPixel(ctlBmp.width / 2, 1)
        val acwrBorder = acwrBmp.getPixel(acwrBmp.width / 2, 1)
        assertTrue(
            "Row 1 CTL colored border must remain distinct from Row 2 neutral ACWR border (darkMode=$darkMode)",
            colorDistance(ctlBorder, acwrBorder) >= 60
        )
    }

    @Test
    fun testRow1KpiCards_uniformColoredBordersWithoutTopAccentBarInLightTheme_att9558() {
        verifyUniformColoredBordersWithoutTopAccentBar(darkMode = false)
    }

    @Test
    fun testRow1KpiCards_uniformColoredBordersWithoutTopAccentBarInDarkAmoledTheme_att9558() {
        verifyUniformColoredBordersWithoutTopAccentBar(darkMode = true)
    }

    @Test
    fun testAthleteProfileContent_defaultsToPmcTabWithThreeMonthsSelectedAndAllFiveRangesSelectable_att10431() {
        val selectedRanges = mutableListOf<MetricsTimeRange>()
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(360.dp)) {
                        AthleteProfileContent(
                            uiState = AthleteProfileUiState(
                                enablePmcModel = true,
                                enableCardioPowerDynamics = true,
                                hasMmpBenchmarks = true,
                                pmcSummary = pixel10SampleSummary(),
                                pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints()
                            ),
                            onSelectPlotMetric = {},
                            onSelectTimeRange = { selectedRanges.add(it) },
                            onSelectHistoryFilter = {},
                            onAddEntry = { _, _, _ -> },
                            onUpdateEntry = { _, _, _, _ -> },
                            onDeleteEntry = { _, _ -> }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Default landing tab when PMC enabled is PMC (Fitness & Ermüdung), followed by HRV & Erholung and Wellness
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsDisplayed().assertIsNotSelected()

        val pmcLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").getUnclippedBoundsInRoot().left
        val hrvLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").getUnclippedBoundsInRoot().left
        val wellnessLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").getUnclippedBoundsInRoot().left
        val bodyLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_body").getUnclippedBoundsInRoot().left
        val mmpLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_mmp").getUnclippedBoundsInRoot().left
        val cardioLeft = composeTestRule.onNodeWithTag("fitness_hub_tab_cardio_power").getUnclippedBoundsInRoot().left
        assertTrue(
            "Tabs must appear in order PMC < HRV < Wellness < Body < MMP < Cardio-Power (pmc=$pmcLeft, hrv=$hrvLeft, wellness=$wellnessLeft, body=$bodyLeft, mmp=$mmpLeft, cardio=$cardioLeft)",
            pmcLeft < hrvLeft && hrvLeft < wellnessLeft && wellnessLeft < bodyLeft && bodyLeft < mmpLeft && mmpLeft < cardioLeft
        )

        // Default PMC time range pill is 3M, while all 5 pills (1M, 3M, 6M, 1Y, ALL) remain displayed and clickable
        composeTestRule.onNodeWithTag("pmc_range_THREE_MONTHS").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("pmc_range_ONE_MONTH").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithTag("pmc_range_SIX_MONTHS").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithTag("pmc_range_ONE_YEAR").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithTag("pmc_range_ALL").assertIsDisplayed().assertIsNotSelected()

        for (range in MetricsTimeRange.entries) {
            composeTestRule.onNodeWithTag("pmc_range_${range.name}").performClick()
        }
        assertEquals(MetricsTimeRange.entries.toList(), selectedRanges)
    }

    @Test
    fun testAthleteProfileContent_whenPmcDisabled_landsDirectlyOnHrvTab_att10431() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        enablePmcModel = false,
                        enableCardioPowerDynamics = true,
                        hasMmpBenchmarks = false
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
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsDisplayed().assertIsNotSelected()
    }

    @Test
    fun testAthleteProfileContent_coldStartAsyncPmcHydrationLandsOnPmcAndPreventsDoubleShift_att10431() {
        var uiState by mutableStateOf(
            AthleteProfileUiState(
                enablePmcModel = false,
                hasLoadedTuningConfig = false,
                pmcSummary = pixel10SampleSummary(),
                pmcPlotPoints = pixel10ZeroCtlNegativeTsbPoints()
            )
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AthleteProfileContent(
                    uiState = uiState,
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Frame 1: persisted DataStore emits enablePmcModel = true -> must land cleanly on Page 0 (PMC) with 3M selected
        uiState = uiState.copy(enablePmcModel = true, hasLoadedTuningConfig = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_pmc").assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithTag("pmc_range_THREE_MONTHS").assertIsDisplayed().assertIsSelected()

        // Post-hydration: disable PMC (lands on HRV), then re-enable PMC -> HRV stays selected (no double-shift to Wellness!)
        uiState = uiState.copy(enablePmcModel = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()

        uiState = uiState.copy(enablePmcModel = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsSelected()
        composeTestRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsNotSelected()
    }

    private fun realisticRampAndTaperPmcSummary(): PmcSummaryResult {
        val dayMs = 86_400_000L
        val startMs = 1_787_443_200_000L
        val samples = mutableListOf<WorkoutTrainingLoadSample>()
        // Days 0..14: early build-up (Aufbauphase, C28 < 20)
        for (d in 0 until 15 step 2) {
            samples.add(WorkoutTrainingLoadSample(timestampMs = startMs + d * dayMs + 3600_000L, activeTimeSeconds = 3600, powerTss = 55.0))
        }
        // Days 15..35: steep block pushing C28 >= 20 through Danger -> High Load -> Sweet Spot
        for (d in 15 until 36) {
            val tss = when {
                d < 22 -> 95.0
                d < 30 -> 70.0
                else -> 55.0
            }
            samples.add(WorkoutTrainingLoadSample(timestampMs = startMs + d * dayMs + 3600_000L, activeTimeSeconds = 3600, powerTss = tss))
        }
        // Days 36..49: moderate steady training -> Sweet Spot
        for (d in 36 until 50 step 2) {
            samples.add(WorkoutTrainingLoadSample(timestampMs = startMs + d * dayMs + 3600_000L, activeTimeSeconds = 3600, powerTss = 65.0))
        }
        // Days 50..59: taper toward < 0.80
        for (d in 50 until 60 step 3) {
            samples.add(WorkoutTrainingLoadSample(timestampMs = startMs + d * dayMs + 3600_000L, activeTimeSeconds = 1800, powerTss = 25.0))
        }
        return PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = samples,
            nowMs = startMs + 59 * dayMs + 3600_000L,
            zoneId = ZoneOffset.UTC
        )
    }

    @Test
    fun testAcwrTrendChartAnd28dToggle_defaultOffAndToggleOverlaysCurveWithoutCrowdingPmcLegend_tstUi2814_1_2() {
        val summary = realisticRampAndTaperPmcSummary()
        assertTrue("Fixture must include both Aufbauphase and active ACWR days", summary.dailyPoints.any { it.acwr == null && it.rawAcwr != null } && summary.dailyPoints.any { it.acwr != null })

        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(360.dp).padding(16.dp)) {
                        PerformanceManagementChartCard(
                            pmcSummary = summary,
                            pmcPlotPoints = summary.dailyPoints,
                            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. PMC legend remains strictly 3 items on a single horizontal row
        val ctlBounds = composeTestRule.onNodeWithTag("pmc_legend_ctl", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val atlBounds = composeTestRule.onNodeWithTag("pmc_legend_atl", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val tsbBounds = composeTestRule.onNodeWithTag("pmc_legend_tsb", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "PMC legend items must remain on one single horizontal row (ctl=$ctlBounds, atl=$atlBounds, tsb=$tsbBounds)",
            abs(ctlBounds.top.value - atlBounds.top.value) < 4f && abs(ctlBounds.top.value - tsbBounds.top.value) < 4f
        )

        // 2. ACWR section, title, Canvas, and right-aligned 28d toggle chip render cleanly below PMC
        val pmcCanvasBounds = composeTestRule.onNodeWithTag("pmc_chart_canvas", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val acwrSectionBounds = composeTestRule.onNodeWithTag("acwr_trend_section", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("ACWR section must render below PMC chart", acwrSectionBounds.top >= pmcCanvasBounds.bottom)
        composeTestRule.onNodeWithTag("acwr_trend_canvas", useUnmergedTree = true).assertIsDisplayed()

        // 3. ACWR title and 28d toggle label must not ellipsize or wrap on 360dp DE
        for (tag in listOf("acwr_trend_title", "acwr_toggle_28d_label")) {
            val layoutResults = mutableListOf<TextLayoutResult>()
            composeTestRule.onNodeWithTag(tag, useUnmergedTree = true)
                .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layoutResults)
            assertTrue("Expected TextLayoutResult for $tag", layoutResults.isNotEmpty())
            val lr = layoutResults.first()
            assertEquals("Text '$tag' must stay single-line on 360dp DE", 1, lr.lineCount)
            assertFalse("Text '$tag' must not ellipsize on 360dp DE", lr.isLineEllipsized(0))
        }

        // 4. 28d toggle defaults OFF, toggling ON mutates PMC Canvas pixels (dashed teal 28d curve), toggling OFF restores
        val toggleNode = composeTestRule.onNodeWithTag("acwr_toggle_28d_chip", useUnmergedTree = true)
        toggleNode.assertIsDisplayed().assertIsNotSelected()
        val pmcBmpOff = composeTestRule.onNodeWithTag("pmc_chart_canvas", useUnmergedTree = true).captureToImage().asAndroidBitmap()

        toggleNode.performClick()
        composeTestRule.waitForIdle()
        toggleNode.assertIsSelected()
        val pmcBmpOn = composeTestRule.onNodeWithTag("pmc_chart_canvas", useUnmergedTree = true).captureToImage().asAndroidBitmap()

        var diffPixels = 0
        for (y in 0 until minOf(pmcBmpOff.height, pmcBmpOn.height)) {
            for (x in 0 until minOf(pmcBmpOff.width, pmcBmpOn.width)) {
                if (pmcBmpOff.getPixel(x, y) != pmcBmpOn.getPixel(x, y)) diffPixels++
            }
        }
        assertTrue("Toggling 28d chip ON must draw dashed 28d curve onto PMC canvas (diffPixels=$diffPixels)", diffPixels > 40)

        toggleNode.performClick()
        composeTestRule.waitForIdle()
        toggleNode.assertIsNotSelected()
    }

    @Test
    fun testAcwrTrendChart_hiddenWhenPmcPlotPointsEmpty_tstUi2814_1() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp).padding(16.dp)) {
                    PerformanceManagementChartCard(
                        pmcSummary = PmcSummaryResult(),
                        pmcPlotPoints = emptyList(),
                        selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("acwr_trend_section", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("pmc_info_button", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun testPmcInfoButton_opensLocalizedInfoSheetAndDismissesCleanly_tstUi2814_3() {
        val summary = realisticRampAndTaperPmcSummary()
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(360.dp).padding(16.dp)) {
                        PerformanceManagementChartCard(
                            pmcSummary = summary,
                            pmcPlotPoints = summary.dailyPoints,
                            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Hidden by default
        composeTestRule.onNodeWithTag("pmc_acwr_info_body", useUnmergedTree = true).assertDoesNotExist()

        // Tap (i) -> opens sheet with core metrics, ACWR 7d/28d, 4 zones, Aufbauphase, and 7T-Steigerung
        composeTestRule.onNodeWithTag("pmc_info_button", useUnmergedTree = true).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("pmc_acwr_info_body", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Belastungssteuerung & ACWR").assertIsDisplayed()
        composeTestRule.onNodeWithText("Fitness, Ermüdung & Form").assertIsDisplayed()
        composeTestRule.onNodeWithText("Belastungsquote (ACWR = 7d / 28d)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Aufbauphase (28d < 20)").assertIsDisplayed()
        assertEquals(2, composeTestRule.onAllNodesWithText("7T-Steigerung").fetchSemanticsNodes().size)

        // Dismiss via close button
        composeTestRule.onNodeWithTag("pmc_info_close_button", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pmc_acwr_info_body", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun testStringsPmc_9LocaleTrademarkFreeParity_tstUi2814_4() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val localeTags = listOf("en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")
        val requiredResources = listOf(
            "athlete_profile_acwr_trend_title" to R.string.athlete_profile_acwr_trend_title,
            "athlete_profile_acwr_28d_toggle" to R.string.athlete_profile_acwr_28d_toggle,
            "athlete_profile_acwr_28d_toggle_cd" to R.string.athlete_profile_acwr_28d_toggle_cd,
            "pmc_info_dialog_title" to R.string.pmc_info_dialog_title,
            "pmc_info_core_title" to R.string.pmc_info_core_title,
            "pmc_info_fitness_desc" to R.string.pmc_info_fitness_desc,
            "pmc_info_fatigue_desc" to R.string.pmc_info_fatigue_desc,
            "pmc_info_form_desc" to R.string.pmc_info_form_desc,
            "pmc_info_acwr_title" to R.string.pmc_info_acwr_title,
            "pmc_info_acwr_desc" to R.string.pmc_info_acwr_desc,
            "pmc_info_acwr_zone_under_desc" to R.string.pmc_info_acwr_zone_under_desc,
            "pmc_info_acwr_zone_sweet_desc" to R.string.pmc_info_acwr_zone_sweet_desc,
            "pmc_info_acwr_zone_caution_desc" to R.string.pmc_info_acwr_zone_caution_desc,
            "pmc_info_acwr_zone_danger_desc" to R.string.pmc_info_acwr_zone_danger_desc,
            "pmc_info_building_base_title" to R.string.pmc_info_building_base_title,
            "pmc_info_building_base_desc" to R.string.pmc_info_building_base_desc,
            "pmc_info_ramp_title" to R.string.pmc_info_ramp_title,
            "pmc_info_ramp_desc" to R.string.pmc_info_ramp_desc
        )
        val forbiddenTrademarks = listOf(
            Regex("""\bCTL\b"""),
            Regex("""\bATL\b"""),
            Regex("""\bTSB\b"""),
            Regex("""\bTSS\b"""),
            Regex("""\bPMC\b"""),
            Regex("""Performance Management Chart""", RegexOption.IGNORE_CASE),
            Regex("""Training Stress Score""", RegexOption.IGNORE_CASE)
        )
        for (tag in localeTags) {
            val localizedConfig = Configuration(baseContext.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(tag))
            }
            val localizedResources = baseContext.createConfigurationContext(localizedConfig).resources
            for ((key, resId) in requiredResources) {
                val value = localizedResources.getString(resId)
                assertTrue("Missing or blank key '$key' in locale '$tag'", value.isNotBlank())
                for (pattern in forbiddenTrademarks) {
                    assertFalse(
                        "Peaksware trademark '${pattern.pattern}' forbidden in locale '$tag' key '$key': $value",
                        pattern.containsMatchIn(value)
                    )
                }
            }
        }
    }

    @Test
    fun testCaptureAtt10870VisualVerificationPngs_lightDark28dOnOffAndInfoDialog_tstUi2814_4() {
        val summary = realisticRampAndTaperPmcSummary()
        val outDir = File("/tmp/att10870_verify")
        outDir.mkdirs()

        // 1. Light (28d OFF) vs Dark AMOLED (28d ON) on 360dp German viewport
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                Row(
                    modifier = Modifier
                        .testTag("att10870_pmc_acwr_light_dark")
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Light (360dp DE, 28d OFF)")
                                PerformanceManagementChartCard(
                                    pmcSummary = summary,
                                    pmcPlotPoints = summary.dailyPoints,
                                    selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS,
                                    initialShowChronic28dOverlay = false
                                )
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Dark AMOLED (360dp DE, 28d ON)")
                                PerformanceManagementChartCard(
                                    pmcSummary = summary,
                                    pmcPlotPoints = summary.dailyPoints,
                                    selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS,
                                    initialShowChronic28dOverlay = true
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val chartBmp = composeTestRule.onNodeWithTag("att10870_pmc_acwr_light_dark").captureToImage().asAndroidBitmap()
        val chartFile = File(outDir, "ATT-10870_pmc_acwr_light_dark.png")
        FileOutputStream(chartFile).use { chartBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Chart PNG must be written", chartFile.exists() && chartFile.length() > 1024L)
    }

    @Test
    fun testCaptureAtt10870InfoSheetVisualVerificationPng_lightAndDarkAmoled_tstUi2814_4() {
        val outDir = File("/tmp/att10870_verify")
        outDir.mkdirs()

        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                Row(
                    modifier = Modifier
                        .testTag("att10870_info_sheet_light_dark")
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Info Sheet Light (360dp DE)")
                                PmcAcwrInfoSheetBody()
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Info Sheet Dark AMOLED (360dp DE)")
                                PmcAcwrInfoSheetBody()
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val infoBmp = composeTestRule.onNodeWithTag("att10870_info_sheet_light_dark").captureToImage().asAndroidBitmap()
        val infoFile = File(outDir, "ATT-10870_pmc_info_sheet_light_dark.png")
        FileOutputStream(infoFile).use { infoBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Info sheet PNG must be written", infoFile.exists() && infoFile.length() > 1024L)
    }

    @Test
    @Tst("TST-UI-2814")
    fun testAcwrTrendChart_90DayBuildingBaseRendersVisibleDashedGaps_tstUi2814_1() {
        // 90-day dense Aufbauphase (dx ~ 3dp < 5dp dash): batched Path must preserve visible ON/OFF gaps
        val startDay = 20_000L
        val dayMs = 86_400_000L
        val rawConstantAcwr = 1.15
        val points = (0 until 90).map { i ->
            PmcDailyPoint(
                dayEpochIndex = startDay + i,
                dayStartTimestampMs = (startDay + i) * dayMs,
                dailyTss = 18.0,
                ctl = 10.0,
                atl = 13.8,
                tsb = -3.8,
                acwr = null,
                rampRate7d = 1.0,
                tsbZone = TsbReadinessZone.OPTIMAL_OVERLOAD,
                acwrZone = null,
                isAggressiveRampUp = false,
                chronicLoad28d = 12.0,
                rawAcwr = rawConstantAcwr
            )
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp)) {
                    AcwrTrendChartSection(
                        points = points,
                        showChronic28dOverlay = false,
                        onToggleChronic28dOverlay = {},
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("acwr_trend_canvas", useUnmergedTree = true)
            .captureToImage()
            .asAndroidBitmap()

        // Measure pixel brightness along the horizontal band at rawAcwr = 1.15 inside the plot area
        // Matches AcwrTrendChartCanvas geometry: leftPad=40dp, rightPad=14dp, topPad=10dp, bottomPad=22dp
        val density = bmp.width / 336f
        val leftX = (44f * density).toInt().coerceIn(0, bmp.width - 1)
        val rightX = (bmp.width - 18f * density).toInt().coerceIn(leftX + 1, bmp.width - 1)
        val topPadPx = 10f * density
        val plotHPx = (bmp.height - 32f * density).coerceAtLeast(1f)
        val centerY = AthleteMetricsPlotMath.computeAcwrPlotY(rawConstantAcwr, topPadPx, plotHPx)
            .toInt().coerceIn(4, bmp.height - 5)

        // Compare column min-luminance in +/-4px vertical band around centerY against reference zone background
        val bgPixel = bmp.getPixel((leftX + rightX) / 2, (centerY + (12f * density).toInt()).coerceAtMost(bmp.height - 1))
        val bgLum = (android.graphics.Color.red(bgPixel) + android.graphics.Color.green(bgPixel) + android.graphics.Color.blue(bgPixel)) / 3
        var transitions = 0
        var prevIsStroke: Boolean? = null
        var strokeCols = 0
        var gapCols = 0
        for (x in leftX..rightX) {
            var minLum = 255
            for (dy in -4..4) {
                val p = bmp.getPixel(x, (centerY + dy).coerceIn(0, bmp.height - 1))
                val lum = (android.graphics.Color.red(p) + android.graphics.Color.green(p) + android.graphics.Color.blue(p)) / 3
                if (lum < minLum) minLum = lum
            }
            val isStroke = (bgLum - minLum) > 18
            if (isStroke) strokeCols++ else gapCols++
            if (prevIsStroke != null && prevIsStroke != isStroke) {
                transitions++
            }
            prevIsStroke = isStroke
        }

        assertTrue(
            "90-day Aufbauphase curve must render both visible dashes and gaps (strokeCols=$strokeCols, gapCols=$gapCols, transitions=$transitions)",
            strokeCols > 20 && gapCols > 20 && transitions >= 10
        )
    }

    @Test
    @Tst("TST-UI-2814")
    fun testPmcStatBadge_germanWettkampfbereitHasNoSingleCharOrphanWrap_tstUi2814_4() {
        val summary = realisticRampAndTaperPmcSummary()
        assertEquals(TsbReadinessZone.FRESH_RACE_READY, summary.currentTsbZone)

        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val deConfig = Configuration(baseConfig).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides deConfig) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(360.dp)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            PerformanceManagementChartCard(
                                pmcSummary = summary,
                                pmcPlotPoints = summary.dailyPoints,
                                selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val readinessNode = composeTestRule.onNodeWithTag("pmc_tsb_readiness_text", useUnmergedTree = true)
        readinessNode.assertIsDisplayed()
        readinessNode.assertTextEquals("Wettkampfbereit")

        val layoutResults = mutableListOf<TextLayoutResult>()
        readinessNode.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layoutResults)
        assertTrue("Expected TextLayoutResult for pmc_tsb_readiness_text", layoutResults.isNotEmpty())
        val lr = layoutResults.first()
        assertFalse("Wettkampfbereit must not ellipsize", lr.isLineEllipsized(lr.lineCount - 1))
        assertFalse("Wettkampfbereit must not overflow vertically", lr.didOverflowHeight)
        assertEquals(
            "Wettkampfbereit must render cleanly on 1 line with zero single-char orphan wrap on 360dp DE (lines=${lr.lineCount})",
            1,
            lr.lineCount
        )
    }

    @Test
    @Tst("TST-UI-2814.2")
    fun testAcwr28dToggle_persistsAcrossRecreatedCompositionAndRendersDashedCurve_tstUi2814_2() {
        val summary = realisticRampAndTaperPmcSummary()
        var persistedToggle by mutableStateOf(false)
        var compositionGeneration by mutableStateOf(0)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                key(compositionGeneration) {
                    CompositionLocalProvider(
                        LocalPmcChartCallbacks provides PmcChartCallbacks(
                            showChronic28dOverlay = persistedToggle,
                            onToggleChronic28dOverlay = { persistedToggle = it }
                        )
                    ) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            PerformanceManagementChartCard(
                                pmcSummary = summary,
                                pmcPlotPoints = summary.dailyPoints,
                                selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val toggleNode = composeTestRule.onNodeWithTag("acwr_toggle_28d_chip", useUnmergedTree = true)
        toggleNode.assertIsDisplayed().assertIsNotSelected()
        val initialOffBmp = composeTestRule.onNodeWithTag("pmc_chart_canvas", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()

        // 1. Toggle ON -> updates hoisted persisted state & renders dashed 28d curve
        toggleNode.performClick()
        composeTestRule.waitForIdle()
        assertTrue("Toggling 28d ON must invoke callback with true", persistedToggle)
        toggleNode.assertIsSelected()
        val onBmp = composeTestRule.onNodeWithTag("pmc_chart_canvas", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()

        var diffOnVsOff = 0
        for (y in 0 until minOf(initialOffBmp.height, onBmp.height)) {
            for (x in 0 until minOf(initialOffBmp.width, onBmp.width)) {
                if (initialOffBmp.getPixel(x, y) != onBmp.getPixel(x, y)) diffOnVsOff++
            }
        }
        assertTrue("Toggling 28d ON must draw dashed 28d curve (diff=$diffOnVsOff)", diffOnVsOff > 40)

        // 2. Recreate composition from scratch (simulating app restart with persisted true)
        compositionGeneration++
        composeTestRule.waitForIdle()
        toggleNode.assertIsSelected()
        val recreatedOnBmp = composeTestRule.onNodeWithTag("pmc_chart_canvas", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val outDir = File("/tmp/att10905_verify").apply { mkdirs() }
        val cardBmp = composeTestRule.onNodeWithTag("acwr_trend_section", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        FileOutputStream(File(outDir, "ATT-10905_pmc_28d_persisted_acwr_row.png")).use {
            cardBmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        var diffRecreatedOn = 0
        for (y in 0 until minOf(onBmp.height, recreatedOnBmp.height)) {
            for (x in 0 until minOf(onBmp.width, recreatedOnBmp.width)) {
                if (onBmp.getPixel(x, y) != recreatedOnBmp.getPixel(x, y)) diffRecreatedOn++
            }
        }
        assertEquals("Recreated composition with persisted ON must render identical dashed 28d curve", 0, diffRecreatedOn)

        // 3. Toggle OFF -> persists false across recreated composition
        toggleNode.performClick()
        composeTestRule.waitForIdle()
        assertFalse("Toggling 28d OFF must invoke callback with false", persistedToggle)
        compositionGeneration++
        composeTestRule.waitForIdle()
        toggleNode.assertIsNotSelected()
        val recreatedOffBmp = composeTestRule.onNodeWithTag("pmc_chart_canvas", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        var diffRecreatedOff = 0
        for (y in 0 until minOf(initialOffBmp.height, recreatedOffBmp.height)) {
            for (x in 0 until minOf(initialOffBmp.width, recreatedOffBmp.width)) {
                if (initialOffBmp.getPixel(x, y) != recreatedOffBmp.getPixel(x, y)) diffRecreatedOff++
            }
        }
        assertEquals("Recreated composition with persisted OFF must restore OFF canvas", 0, diffRecreatedOff)
    }
}
