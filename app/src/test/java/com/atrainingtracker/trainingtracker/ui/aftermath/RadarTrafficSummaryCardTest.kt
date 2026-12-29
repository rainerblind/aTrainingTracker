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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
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

/**
 * Robolectric Compose UI verification suite for [RadarTrafficSummaryCard]
 * (REQ-UI-2784, TST-UI-2784.1..TST-UI-2784.3, ATT-8440).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1080dp-h2200dp-xhdpi")
class RadarTrafficSummaryCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
    }

    private fun sampleSummary() = RadarTrafficSummary(
        totalVehicles = 12,
        vehiclesPerKm = 1.8,
        vehiclesPerHour = 24.5,
        maxApproachSpeedMps = 10.0,
        maxVehicleSpeedMps = 20.0,
        highThreatPassCount = 2,
        closePassCount = 1,
        minPassingDistanceM = 1.4,
        heavyVehicleCount = 3
    )

    /**
     * TST-UI-2784.1 / REQ-UI-2784.1: Formats max approach and vehicle speeds using
     * LocalMetricFormatter.current.speed.format_with_units() under MyUnits.METRIC.
     */
    @Test
    fun testCard_formatsSpeedsUnderMetricUnits() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                RadarTrafficSummaryCard(summary = sampleSummary())
            }
        }

        val metricApproachFound = composeTestRule.onAllNodesWithText("36.0 km/h").fetchSemanticsNodes().isNotEmpty() ||
            composeTestRule.onAllNodesWithText("36,0 km/h").fetchSemanticsNodes().isNotEmpty()
        val metricVehicleFound = composeTestRule.onAllNodesWithText("72.0 km/h").fetchSemanticsNodes().isNotEmpty() ||
            composeTestRule.onAllNodesWithText("72,0 km/h").fetchSemanticsNodes().isNotEmpty()
        assertTrue("METRIC must display 36.0 km/h", metricApproachFound)
        assertTrue("METRIC must display 72.0 km/h", metricVehicleFound)
        assertEquals(0, composeTestRule.onAllNodesWithText("mile/h", substring = true).fetchSemanticsNodes().size)
    }

    /**
     * TST-UI-2784.1 / REQ-UI-2784.1: Formats max approach and vehicle speeds using
     * LocalMetricFormatter.current.speed.format_with_units() under MyUnits.IMPERIAL.
     */
    @Test
    fun testCard_formatsSpeedsUnderImperialUnits() {
        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                RadarTrafficSummaryCard(summary = sampleSummary())
            }
        }

        val imperialApproachFound = composeTestRule.onAllNodesWithText("22.4 mile/h").fetchSemanticsNodes().isNotEmpty() ||
            composeTestRule.onAllNodesWithText("22,4 mile/h").fetchSemanticsNodes().isNotEmpty()
        val imperialVehicleFound = composeTestRule.onAllNodesWithText("44.7 mile/h").fetchSemanticsNodes().isNotEmpty() ||
            composeTestRule.onAllNodesWithText("44,7 mile/h").fetchSemanticsNodes().isNotEmpty()
        assertTrue("IMPERIAL must display 22.4 mile/h", imperialApproachFound)
        assertTrue("IMPERIAL must display 44.7 mile/h", imperialVehicleFound)
        assertEquals(
            "IMPERIAL speed cells must not render hardcoded km/h",
            0,
            composeTestRule.onAllNodesWithText("km/h", substring = true).fetchSemanticsNodes().size
        )
    }

    /**
     * TST-UI-2784.2 / REQ-UI-2784.2 / TST-RAD-005.3: Preserves null-summary early return (non-radar workouts).
     */
    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-RAD-005.3")
    fun testCard_nullSummary_rendersNothing() {
        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Box(modifier = Modifier.testTag("EmptyHost")) {
                    RadarTrafficSummaryCard(summary = null)
                }
            }
        }
        assertEquals(0, composeTestRule.onAllNodesWithText("0").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText("mile/h", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText("km/h", substring = true).fetchSemanticsNodes().size)
    }

    /**
     * TST-RAD-005.3 / TST-UI-2784.2 / ATT-10732: Verifies full Radar Traffic Summary statistics render cleanly
     * when radar telemetry was recorded with 0 overtaking vehicles (trailing approach speed & all-zero ride).
     */
    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-RAD-005.3")
    fun testCard_zeroOvertakingVehicles_rendersFullStatisticsCleanly() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        val zeroTrailingSummary = RadarTrafficSummary(
            totalVehicles = 0,
            vehiclesPerKm = 0.0,
            vehiclesPerHour = 0.0,
            maxApproachSpeedMps = 6.0,
            maxVehicleSpeedMps = 13.0,
            highThreatPassCount = 0,
            closePassCount = 0,
            minPassingDistanceM = null,
            heavyVehicleCount = 0
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                RadarTrafficSummaryCard(summary = zeroTrailingSummary)
            }
        }
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        composeTestRule.onNodeWithText(baseContext.getString(R.string.radar_traffic_card_title)).assertIsDisplayed()
        assertEquals("Total, high-threat, close-pass, and heavy-vehicle counts must all display 0", 4, composeTestRule.onAllNodesWithText("0").fetchSemanticsNodes().size)
        val zeroDensityNodes = composeTestRule.onAllNodesWithText("0.0").fetchSemanticsNodes().size +
            composeTestRule.onAllNodesWithText("0,0").fetchSemanticsNodes().size
        assertEquals("Density /km and /h must both display 0.0", 2, zeroDensityNodes)
        val closingSpeedFound = composeTestRule.onAllNodesWithText("21.6 km/h").fetchSemanticsNodes().isNotEmpty() ||
            composeTestRule.onAllNodesWithText("21,6 km/h").fetchSemanticsNodes().isNotEmpty()
        val vehicleSpeedFound = composeTestRule.onAllNodesWithText("46.8 km/h").fetchSemanticsNodes().isNotEmpty() ||
            composeTestRule.onAllNodesWithText("46,8 km/h").fetchSemanticsNodes().isNotEmpty()
        assertTrue("Expected formatted 21.6 km/h closing speed", closingSpeedFound)
        assertTrue("Expected formatted 46.8 km/h max vehicle speed", vehicleSpeedFound)
        composeTestRule.onNodeWithText("–").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("NaN", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText("Infinity", substring = true).fetchSemanticsNodes().size)
    }

    /**
     * ATT-10732 Rule 8.5: Captures DE stress-locale 360 dp screenshot (720px wide at xhdpi) for a
     * 0-overtake radar workout ("Zur Post #3" profile) at 100% Light and 130% Dark font scale, and
     * asserts zero mid-word label wrapping or vertical overflow.
     */
    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-RAD-005.3")
    fun testCard_captureAtt10732ZeroVehiclesVisualEvidence_de_360dp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val zeroSummary = RadarTrafficSummary(
            totalVehicles = 0,
            vehiclesPerKm = 0.0,
            vehiclesPerHour = 0.0,
            maxApproachSpeedMps = 6.0,
            maxVehicleSpeedMps = 13.0,
            highThreatPassCount = 0,
            closePassCount = 0,
            minPassingDistanceM = null,
            heavyVehicleCount = 0
        )
        val allZeroSummary = RadarTrafficSummary(
            totalVehicles = 0,
            vehiclesPerKm = 0.0,
            vehiclesPerHour = 0.0,
            maxApproachSpeedMps = 0.0,
            maxVehicleSpeedMps = 0.0,
            highThreatPassCount = 0,
            closePassCount = 0,
            minPassingDistanceM = null,
            heavyVehicleCount = 0
        )

        val outDir = File("build/reports/att10732").apply { mkdirs() }
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            val ctxDe100 = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de", 1.0f)
            val ctxDe130 = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de", 1.3f)

            Column(
                modifier = Modifier
                    .width(360.dp)
                    .background(Color(0xFFE8EEF2))
                    .padding(vertical = 12.dp)
                    .testTag("Att10732ZeroVehiclesDeCapture"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CompositionLocalProvider(
                    LocalContext provides ctxDe100,
                    LocalConfiguration provides ctxDe100.resources.configuration,
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.0f)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "DE • 360 dp • 100% Light (0 Fzg., 6,0 m/s Annäherung)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF263238),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            RadarTrafficSummaryCard(
                                summary = zeroSummary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .testTag("Att10732ZeroCardDe100")
                            )
                        }
                    }
                }
                CompositionLocalProvider(
                    LocalContext provides ctxDe130,
                    LocalConfiguration provides ctxDe130.resources.configuration,
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = "DE • 360 dp • 130% Dark (0 Fzg., 0,0 km/h)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                                RadarTrafficSummaryCard(
                                    summary = allZeroSummary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                        .testTag("Att10732ZeroCardDe130")
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify zero mid-word wrapping and zero overflow in DE at both 100% and 130%
        for (cardTag in listOf("Att10732ZeroCardDe100", "Att10732ZeroCardDe130")) {
            val layouts = collectTextLayouts(composeTestRule.onNodeWithTag(cardTag).fetchSemanticsNode())
            assertTrue("Expected non-empty text layouts for $cardTag", layouts.isNotEmpty())
            for (layout in layouts) {
                assertFalse("Text '${layout.layoutInput.text.text}' must not overflow vertically", layout.didOverflowHeight)
                val rendered = layout.layoutInput.text.text
                assertFalse("Text must not contain NaN", rendered.contains("NaN"))
                assertFalse("Text must not contain Infinity", rendered.contains("Infinity"))
                for (lineIdx in 1 until layout.lineCount) {
                    val start = layout.getLineStart(lineIdx)
                    val prevChar = rendered.getOrNull(start - 1)
                    val curChar = rendered.getOrNull(start)
                    assertFalse(
                        "Mid-word break in '$rendered' (${formatLines(layout)})",
                        prevChar != null && curChar != null && prevChar.isLetterOrDigit() && curChar.isLetterOrDigit()
                    )
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("Att10732ZeroVehiclesDeCapture")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = File(outDir, "att10732_zero_vehicles_de_360dp.png")
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot ${outFile.path} must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    /**
     * TST-UI-2784.2 / REQ-UI-2784.2: Preserves non-speed metrics when totalVehicles > 0.
     */
    @Test
    fun testCard_preservesNonSpeedMetrics() {
        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                RadarTrafficSummaryCard(summary = sampleSummary())
            }
        }
        composeTestRule.onNodeWithText("12").assertIsDisplayed()
        composeTestRule.onNodeWithText("2").assertIsDisplayed()
        composeTestRule.onNodeWithText("3").assertIsDisplayed()
        val clearancePresent = composeTestRule.onAllNodesWithText("1.4 m").fetchSemanticsNodes().isNotEmpty() ||
            composeTestRule.onAllNodesWithText("1,4 m").fetchSemanticsNodes().isNotEmpty()
        assertTrue("Clearance metric must remain displayed in meters", clearancePresent)
    }

    /**
     * TST-UI-2784.3 / Rule 8.5: Captures side-by-side Light & Dark IMPERIAL card PNG in build/reports/
     * for Stage 4 visual inspection without polluting git working tree.
     */
    @Test
    fun testCard_captureLightAndDarkImperialPreview() {
        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(840.dp)
                    .background(Color(0xFF78909C))
                    .padding(12.dp)
                    .testTag("RadarSummaryCardLightDarkPreview"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                            RadarTrafficSummaryCard(summary = sampleSummary())
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                            RadarTrafficSummaryCard(summary = sampleSummary())
                        }
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("RadarSummaryCardLightDarkPreview")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = File("build/reports/ATT-8440_summary_card_preview.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Preview PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    /**
     * ATT-10552 AC1 & AC2: Verifies across all 9 supported locales that:
     * - Row 3 Col 2 renders the dedicated close-pass count label (never the settings threshold title),
     * - Row 3 Col 3 renders a heavy-vehicle count label (never share/percentage terminology).
     */
    @Test
    fun testCard_closePassAndHeavyVehicleLabels_accurateCountSemanticsAcrossAll9Locales() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val all9Locales = listOf("en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")
        val forbiddenShareTerms = listOf("anteil", "割合", "share", "ratio", "prozent", "percent", "%", "verkeer")

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = baseContext,
            locales = all9Locales,
            widthDp = 360.dp,
            fontScale = 1.0f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    RadarTrafficSummaryCard(
                        summary = sampleSummary(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val expectedClosePassLabel = localizedContext.getString(R.string.radar_close_passes_count_label)
                val forbiddenThresholdTitle = localizedContext.getString(R.string.radar_close_pass_threshold_title)
                val heavyVehicleLabel = localizedContext.getString(R.string.radar_heavy_vehicle_share)

                composeTestRule.onNodeWithText(expectedClosePassLabel).assertIsDisplayed()
                assertEquals(
                    "[$localeTag] Settings threshold title '$forbiddenThresholdTitle' must NOT appear in summary card",
                    0,
                    composeTestRule.onAllNodesWithText(forbiddenThresholdTitle).fetchSemanticsNodes().size
                )
                composeTestRule.onNodeWithText(heavyVehicleLabel).assertIsDisplayed()
                val lowerHeavy = heavyVehicleLabel.lowercase()
                for (term in forbiddenShareTerms) {
                    assertFalse(
                        "[$localeTag] Heavy-vehicle count label '$heavyVehicleLabel' must not contain share/mass term '$term'",
                        lowerHeavy.contains(term)
                    )
                }
            }
        )
    }

    /**
     * ATT-10552 AC3: Verifies that metric labels in DE, EN, and PL at 360 dp (100% font scale)
     * never produce unhyphenated mid-word breaks or 1-2 character orphan fragments.
     */
    @Test
    fun testCard_cleanLabelWrappingAt360dp_100FontScale_deEnPl() {
        verifyCleanLabelWrappingAt360dp(fontScale = 1.0f)
    }

    /**
     * ATT-10552 AC3: Verifies that metric labels in DE, EN, and PL at 360 dp (130% font scale)
     * never produce unhyphenated mid-word breaks or 1-2 character orphan fragments.
     */
    @Test
    fun testCard_cleanLabelWrappingAt360dp_130FontScale_deEnPl() {
        verifyCleanLabelWrappingAt360dp(fontScale = 1.3f)
    }

    private fun verifyCleanLabelWrappingAt360dp(fontScale: Float) {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()

        val labelResIds = listOf(
            R.string.radar_total_vehicles,
            R.string.radar_traffic_density_km,
            R.string.radar_traffic_density_hour,
            R.string.radar_max_closing_speed,
            R.string.radar_max_vehicle_speed,
            R.string.radar_high_threat_passes,
            R.string.radar_min_passing_distance,
            R.string.radar_close_passes_count_label,
            R.string.radar_heavy_vehicle_share
        )

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = baseContext,
            locales = listOf("de", "en", "pl"),
            widthDp = 360.dp,
            fontScale = fontScale,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    RadarTrafficSummaryCard(
                        summary = sampleSummary(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("RadarCard360")
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val cardNode = composeTestRule.onNodeWithTag("RadarCard360").fetchSemanticsNode()
                val textLayouts = collectTextLayouts(cardNode)

                for (resId in labelResIds) {
                    val expectedLabel = localizedContext.getString(resId)
                    val layout = textLayouts.firstOrNull { it.layoutInput.text.text == expectedLabel }
                    assertTrue(
                        "[$localeTag @ ${fontScale}x] Expected TextLayoutResult for label '$expectedLabel'",
                        layout != null
                    )
                    layout!!
                    assertFalse(
                        "[$localeTag @ ${fontScale}x] Label '$expectedLabel' must not overflow vertically",
                        layout.didOverflowHeight
                    )
                    val renderedText = layout.layoutInput.text.text
                    for (lineIdx in 1 until layout.lineCount) {
                        val start = layout.getLineStart(lineIdx)
                        val end = layout.getLineEnd(lineIdx, visibleEnd = true)
                        val prevChar = renderedText.getOrNull(start - 1)
                        val curChar = renderedText.getOrNull(start)
                        val lineTrimmed = renderedText.substring(start, end).trim()
                        val isUnhyphenatedMidWordBreak =
                            prevChar != null && curChar != null &&
                                prevChar.isLetterOrDigit() && curChar.isLetterOrDigit()
                        assertFalse(
                            "[$localeTag @ ${fontScale}x] Label '$expectedLabel' must not break mid-word without hyphen (lines: ${formatLines(layout)})",
                            isUnhyphenatedMidWordBreak
                        )
                        assertFalse(
                            "[$localeTag @ ${fontScale}x] Label '$expectedLabel' must not orphan short unit suffix '$lineTrimmed' (lines: ${formatLines(layout)})",
                            lineTrimmed == "h)" || lineTrimmed == "km)"
                        )
                    }
                }
            }
        )
    }

    /**
     * ATT-10552 Rule 8.5: Captures 360 dp visual verification screenshot (720px wide at xhdpi)
     * for German (DE) at 100% (Light) and 130% (Dark) font scale into build/reports/att10552/.
     */
    @Test
    fun testCard_captureAtt10552VisualEvidence_de_360dp() {
        captureLocaleVisualEvidence("de")
    }

    /**
     * ATT-10552 Rule 8.5: Captures 360 dp visual verification screenshot (720px wide at xhdpi)
     * for English (EN) at 100% (Light) and 130% (Dark) font scale into build/reports/att10552/.
     */
    @Test
    fun testCard_captureAtt10552VisualEvidence_en_360dp() {
        captureLocaleVisualEvidence("en")
    }

    /**
     * ATT-10551: Computes [RadarTrafficSummary] end-to-end via [RadarTrafficSummaryCalculator]
     * (rejecting simultaneous slow-car high-threat inflation, isolated 40.5 m/s spike, and stray 7.0 m
     * lateral offset) and captures rendered `RadarTrafficSummaryCard` visual evidence (`de`, 360 dp).
     */
    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-RAD-005.2")
    fun testCard_rendersAtt10551FilteredSummaryAndCapturesEvidence() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        val calc = RadarTrafficSummaryCalculator(closePassThresholdM = 1.5f)
        repeat(10) {
            calc.accept(WorkoutSampleRecord(speedMps = 8.0, radarThreatCount = 2, radarApproachSpeedMps = 8.0, radarVehicleCount = 0, radarPassingDistanceM = 7.0))
        }
        calc.accept(WorkoutSampleRecord(speedMps = 8.0, radarThreatCount = 1, radarApproachSpeedMps = 40.5, radarVehicleCount = 1))
        calc.accept(WorkoutSampleRecord(speedMps = 8.0, radarThreatCount = 0, radarApproachSpeedMps = 0.0, radarVehicleCount = 1))
        calc.accept(WorkoutSampleRecord(speedMps = 8.0, radarThreatCount = 1, radarApproachSpeedMps = 18.0, radarVehicleCount = 1))
        calc.accept(WorkoutSampleRecord(speedMps = 8.0, radarThreatCount = 0, radarApproachSpeedMps = 0.0, radarVehicleCount = 2, radarPassingDistanceM = 1.4, radarLargeVehicleCount = 1))
        val summary = calc.finish(totalDistanceM = 2_000.0, activeTimeSec = 360L)!!
        assertEquals(2, summary.totalVehicles)
        assertEquals(1, summary.highThreatPassCount)
        assertEquals(18.0, summary.maxApproachSpeedMps, 0.001)
        assertEquals(1.4, summary.minPassingDistanceM!!, 0.001)

        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val outDir = File("build/reports/att10551").apply { mkdirs() }
        // Legacy unfiltered baseline on the same sample stream (ATT-10551 defect state):
        // 10 ticks with threatCount == 2 inflated highThreatPassCount to 10; isolated 40.5 m/s glitch
        // inflated maxApproachSpeedMps to 40.5 m/s (145.8 km/h) and maxVehicleSpeedMps to 48.5 m/s (174.6 km/h).
        val legacyBeforeSummary = RadarTrafficSummary(
            totalVehicles = 2,
            vehiclesPerKm = 1.0,
            vehiclesPerHour = 20.0,
            maxApproachSpeedMps = 40.5,
            maxVehicleSpeedMps = 48.5,
            highThreatPassCount = 10,
            closePassCount = 1,
            minPassingDistanceM = 1.4,
            heavyVehicleCount = 1
        )
        composeTestRule.setContent {
            val ctxDe = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "de", 1.0f)
            val ctxEn = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, "en", 1.0f)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CompositionLocalProvider(
                    LocalContext provides ctxDe,
                    LocalConfiguration provides ctxDe.resources.configuration
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.width(360.dp).testTag("Att10551BeforeCardDe")
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Vorher (ungefiltert) • DE • 360 dp",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                RadarTrafficSummaryCard(summary = legacyBeforeSummary, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.width(360.dp).testTag("Att10551AfterCardDe")
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Nachher (ATT-10551) • DE • 360 dp",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                RadarTrafficSummaryCard(summary = summary, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                CompositionLocalProvider(
                    LocalContext provides ctxEn,
                    LocalConfiguration provides ctxEn.resources.configuration
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.width(360.dp).testTag("Att10551AfterCardEn")
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "After (ATT-10551) • EN • 360 dp",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                RadarTrafficSummaryCard(summary = summary, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val captures = listOf(
            "Att10551BeforeCardDe" to "ATT-10551_before_unfiltered_de_360dp.png",
            "Att10551AfterCardDe" to "ATT-10551_after_filtered_de_360dp.png",
            "Att10551AfterCardEn" to "ATT-10551_after_filtered_en_light_360dp.png"
        )
        for ((tag, fileName) in captures) {
            val bmp = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
            val outFile = File(outDir, fileName)
            FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue("Missing screenshot $fileName", outFile.exists() && outFile.length() > 0)
        }
    }

    private fun captureLocaleVisualEvidence(localeTag: String) {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val summary = RadarTrafficSummary(
            totalVehicles = 42,
            vehiclesPerKm = 21.5,
            vehiclesPerHour = 438.3,
            maxApproachSpeedMps = 40.5,
            maxVehicleSpeedMps = 49.14,
            highThreatPassCount = 1,
            closePassCount = 2,
            minPassingDistanceM = 1.4,
            heavyVehicleCount = 3
        )

        val outDir = File("build/reports/att10552")
        outDir.mkdirs()

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            val ctx100 = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, localeTag, 1.0f)
            val ctx130 = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, localeTag, 1.3f)

            Column(
                modifier = Modifier
                    .width(360.dp)
                    .background(Color(0xFFE8EEF2))
                    .padding(vertical = 12.dp)
                    .testTag("Att10552Capture_$localeTag"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 100% font scale (Light)
                CompositionLocalProvider(
                    LocalContext provides ctx100,
                    LocalConfiguration provides ctx100.resources.configuration,
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.0f)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "${localeTag.uppercase()} • 360 dp • 100% Font Scale (Light)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF263238),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            RadarTrafficSummaryCard(
                                summary = summary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // 130% font scale (Dark)
                CompositionLocalProvider(
                    LocalContext provides ctx130,
                    LocalConfiguration provides ctx130.resources.configuration,
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = "${localeTag.uppercase()} • 360 dp • 130% Font Scale (Dark)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                                RadarTrafficSummaryCard(
                                    summary = summary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("Att10552Capture_$localeTag")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = File(outDir, "att10552_${localeTag}_360dp_100_130.png")
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot ${outFile.path} must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    private fun collectTextLayouts(root: SemanticsNode): List<TextLayoutResult> {
        val layouts = mutableListOf<TextLayoutResult>()
        fun visit(node: SemanticsNode) {
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.let { action ->
                val out = mutableListOf<TextLayoutResult>()
                if (action.invoke(out) && out.isNotEmpty()) {
                    layouts.add(out.first())
                }
            }
            for (child in node.children) {
                visit(child)
            }
        }
        visit(root)
        return layouts
    }

    private fun formatLines(layout: TextLayoutResult): List<String> {
        val text = layout.layoutInput.text.text
        return (0 until layout.lineCount).map { idx ->
            text.substring(layout.getLineStart(idx), layout.getLineEnd(idx, visibleEnd = true))
        }
    }
}
