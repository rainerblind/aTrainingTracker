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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.ui.equipment

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/**
 * Behavioral Robolectric Compose UI and Rule 8.5 visual evidence suite for
 * [WheelCircumferenceHistoryChart] verifying distinct high-contrast Front vs. Rear colors across
 * Light, Dark, AMOLED, and 360dp German stress-locale themes (`REQ-SEN-038.4`, `TST-SEN-038.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xxhdpi")
class WheelCircumferenceHistoryChartUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun sampleMultiWheelHistory(): List<WheelCircumferenceRecord> = listOf(
        WheelCircumferenceRecord(1, 10, 1_700_000_000_000L, WheelPosition.FRONT, 2138),
        WheelCircumferenceRecord(2, 10, 1_700_086_400_000L, WheelPosition.FRONT, 2134),
        WheelCircumferenceRecord(3, 10, 1_700_172_800_000L, WheelPosition.FRONT, 2129),
        WheelCircumferenceRecord(4, 10, 1_700_259_200_000L, WheelPosition.FRONT, 2123),
        WheelCircumferenceRecord(5, 10, 1_700_000_000_000L, WheelPosition.REAR, 2126),
        WheelCircumferenceRecord(6, 10, 1_700_086_400_000L, WheelPosition.REAR, 2121),
        WheelCircumferenceRecord(7, 10, 1_700_172_800_000L, WheelPosition.REAR, 2116),
        WheelCircumferenceRecord(8, 10, 1_700_259_200_000L, WheelPosition.REAR, 2109)
    )

    private fun countMatchingPixels(bitmap: Bitmap, targetArgb: Int, tolerance: Int = 24): Int {
        val tr = (targetArgb shr 16) and 0xFF
        val tg = (targetArgb shr 8) and 0xFF
        val tb = targetArgb and 0xFF
        var matches = 0
        for (y in 0 until bitmap.height step 2) {
            for (x in 0 until bitmap.width step 2) {
                val px = bitmap.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                if (abs(r - tr) <= tolerance && abs(g - tg) <= tolerance && abs(b - tb) <= tolerance) {
                    matches++
                }
            }
        }
        return matches
    }

    // REQ-SEN-038.4 / TST-SEN-038.4: Distinct Blue vs. Deep/Coral Orange Front/Rear curves & legend dots render visibly in Light, Dark, and AMOLED themes (Rule 8.5 PNG capture)
    @Test
    @Tst("TST-SEN-038.4")
    fun testWheelCircumferenceHistoryChart_lightDarkAmoledDistinctSeriesAndCapturePng_rule85_tstSen038_4() {
        val records = sampleMultiWheelHistory()

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("Att9951ChartLightDarkAmoledRoot"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("Att9951ChartLight")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Light Theme — Front (#1565C0) vs. Rear (#BF360C)", style = MaterialTheme.typography.titleMedium)
                            WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("Att9951ChartDark")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Dark Theme — Front (#64B5F6) vs. Rear (#FF8A65)", style = MaterialTheme.typography.titleMedium)
                            WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("Att9951ChartAmoled")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("AMOLED Theme — Front (#64B5F6) vs. Rear (#FF8A65)", style = MaterialTheme.typography.titleMedium)
                            WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})
                        }
                    }
                }
            }
        }

        val lightBmp = composeTestRule.onNodeWithTag("Att9951ChartLight").captureToImage().asAndroidBitmap()
        val darkBmp = composeTestRule.onNodeWithTag("Att9951ChartDark").captureToImage().asAndroidBitmap()
        val amoledBmp = composeTestRule.onNodeWithTag("Att9951ChartAmoled").captureToImage().asAndroidBitmap()

        val lightPalette = TTColor.resolveWheelCircumferenceChartPalette(isDarkTheme = false)
        val darkPalette = TTColor.resolveWheelCircumferenceChartPalette(isDarkTheme = true)

        assertTrue(
            "Light chart must render Front Blue (#1565C0) pixels",
            countMatchingPixels(lightBmp, lightPalette.front.toArgb()) > 20
        )
        assertTrue(
            "Light chart must render Rear Deep Orange (#BF360C) pixels",
            countMatchingPixels(lightBmp, lightPalette.rear.toArgb()) > 20
        )
        assertTrue(
            "Dark chart must render Front Light Blue (#64B5F6) pixels",
            countMatchingPixels(darkBmp, darkPalette.front.toArgb()) > 20
        )
        assertTrue(
            "Dark chart must render Rear Coral Orange (#FF8A65) pixels",
            countMatchingPixels(darkBmp, darkPalette.rear.toArgb()) > 20
        )
        assertTrue(
            "AMOLED chart must render Front Light Blue (#64B5F6) pixels",
            countMatchingPixels(amoledBmp, darkPalette.front.toArgb()) > 20
        )
        assertTrue(
            "AMOLED chart must render Rear Coral Orange (#FF8A65) pixels",
            countMatchingPixels(amoledBmp, darkPalette.rear.toArgb()) > 20
        )

        val combinedBmp = composeTestRule.onNodeWithTag("Att9951ChartLightDarkAmoledRoot")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-9951/screenshots/ATT-9951_chart_light_dark_amoled.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            combinedBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Captured Light/Dark/AMOLED PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    // REQ-SEN-038.4 / TST-SEN-038.4: 360dp German stress-locale renders Front, Rear, Unspecified legends and Reset button cleanly without clipping (Rule 8.5 PNG capture)
    @Test
    @Tst("TST-SEN-038.4")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h740dp-xhdpi")
    fun testWheelCircumferenceHistoryChart_de360dpStressLocaleUnclippedAndCapturePng_rule85_tstSen038_4() {
        val records = sampleMultiWheelHistory() + listOf(
            WheelCircumferenceRecord(9, 10, 1_700_043_200_000L, WheelPosition.UNSPECIFIED, 2118),
            WheelCircumferenceRecord(10, 10, 1_700_216_000_000L, WheelPosition.UNSPECIFIED, 2114)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("Att9951ChartDe360dpRoot")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("DE 360dp — Front / Rear / Unspecified", style = MaterialTheme.typography.titleMedium)
                        WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})
                    }
                }
            }
        }

        val labels = listOf(
            context.getString(R.string.equipment_tpms_history_title),
            context.getString(R.string.equipment_tpms_front_legend),
            context.getString(R.string.equipment_tpms_rear_legend),
            context.getString(R.string.equipment_tpms_unspecified_legend),
            context.getString(R.string.equipment_tpms_reset_baseline)
        )
        for (label in labels) {
            val node = composeTestRule.onNodeWithText(label)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("Label '$label' must fit within 360.dp (right=${bounds.right})", bounds.right <= 360.dp)
        }

        val bmp = composeTestRule.onNodeWithTag("Att9951ChartDe360dpRoot")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-9951/screenshots/ATT-9951_chart_de_360dp.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Captured DE 360dp PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    private fun countMatchingPixelsInXBand(
        bitmap: Bitmap,
        targetArgb: Int,
        minXFraction: Float,
        maxXFraction: Float,
        tolerance: Int = 28
    ): Int {
        val tr = (targetArgb shr 16) and 0xFF
        val tg = (targetArgb shr 8) and 0xFF
        val tb = targetArgb and 0xFF
        val xStart = (bitmap.width * minXFraction).toInt().coerceIn(0, bitmap.width)
        val xEnd = (bitmap.width * maxXFraction).toInt().coerceIn(0, bitmap.width)
        var matches = 0
        for (y in 0 until bitmap.height) {
            for (x in xStart until xEnd) {
                val px = bitmap.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                if (abs(r - tr) <= tolerance && abs(g - tg) <= tolerance && abs(b - tb) <= tolerance) {
                    matches++
                }
            }
        }
        return matches
    }

    private fun att10036MisalignedHistory(): List<WheelCircumferenceRecord> {
        val zone = ZoneId.systemDefault()
        val day0 = LocalDate.of(2026, 11, 1).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val dayMs = 86_400_000L
        return listOf(
            WheelCircumferenceRecord(1, 10, day0, WheelPosition.FRONT, 2136),
            WheelCircumferenceRecord(2, 10, day0 + 10 * dayMs, WheelPosition.FRONT, 2124),
            WheelCircumferenceRecord(3, 10, day0 + 20 * dayMs, WheelPosition.FRONT, 2110),
            WheelCircumferenceRecord(4, 10, day0 + 30 * dayMs, WheelPosition.FRONT, 2096),
            WheelCircumferenceRecord(5, 10, day0, WheelPosition.REAR, 2122),
            WheelCircumferenceRecord(6, 10, day0 + 15 * dayMs, WheelPosition.REAR, 2090)
        )
    }

    private fun att10036ScreenshotDir(): File {
        val buildDir = if (File("build").exists()) File("build") else File("app/build")
        return File(buildDir, "outputs/att10036_screenshots").apply { mkdirs() }
    }

    // REQ-SEN-030.4 / TST-SEN-030.4 (ATT-10036 AC #1 & #2): Misaligned Front (4 pts) vs Rear (2 pts at days 0,15) aligns chronologically with mm Y-axis & date X-axis across Light, Dark, and AMOLED
    @Test
    @Tst("TST-SEN-030.4")
    fun testWheelCircumferenceHistoryChart_misalignedFrontRearChronologicalXAndAxesLightDarkAmoled_att10036() {
        val records = att10036MisalignedHistory()
        val expectedPlotData = buildWheelChartPlotData(records, locale = Locale.getDefault())

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("Att10036LightDarkAmoledRoot"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("Att10036LightCard")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Light — Front (0,10,20,30d) vs Rear (0,15d)", style = MaterialTheme.typography.titleMedium)
                            WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Dark — Front (0,10,20,30d) vs Rear (0,15d)", style = MaterialTheme.typography.titleMedium)
                            WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("AMOLED — Front (0,10,20,30d) vs Rear (0,15d)", style = MaterialTheme.typography.titleMedium)
                            WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})
                        }
                    }
                }
            }
        }

        // Verify all mm Y-axis labels and date X-axis labels are rendered in Compose semantics (3 cards -> 3 occurrences each)
        expectedPlotData.yAxisSpec.ticksDescending.forEach { tick ->
            assertEquals(
                "Expected Y-axis label '${tick.label}' in all 3 theme cards",
                3,
                composeTestRule.onAllNodesWithText(tick.label).fetchSemanticsNodes().size
            )
        }
        expectedPlotData.xAxisTicks.forEach { tick ->
            assertEquals(
                "Expected X-axis date label '${tick.label}' in all 3 theme cards",
                3,
                composeTestRule.onAllNodesWithText(tick.label).fetchSemanticsNodes().size
            )
        }

        // Pixel-level AC #1 check on the Light plot canvas (index 0 of 3 theme cards):
        // Rear has points at day 0 (0%) and day 15 (50%) -> Rear pixels must exist in [0%, 58%] and NOT in [65%, 100%]
        // Front reaches day 30 (100%) -> Front pixels MUST exist in [80%, 100%]
        val plotBmp = composeTestRule.onAllNodesWithTag("wheel_circumference_plot_canvas")[0]
            .captureToImage()
            .asAndroidBitmap()
        val lightPalette = TTColor.resolveWheelCircumferenceChartPalette(isDarkTheme = false)
        val rearLeftHalfPixels = countMatchingPixelsInXBand(plotBmp, lightPalette.rear.toArgb(), 0.0f, 0.58f)
        val rearRightQuarterPixels = countMatchingPixelsInXBand(plotBmp, lightPalette.rear.toArgb(), 0.65f, 1.0f)
        val frontRightEdgePixels = countMatchingPixelsInXBand(plotBmp, lightPalette.front.toArgb(), 0.80f, 1.0f)

        assertTrue("Rear series must render in left half (0%..58%), found=$rearLeftHalfPixels", rearLeftHalfPixels > 20)
        assertEquals(
            "Rear day-15 series must NOT stretch into right band (65%..100%), found=$rearRightQuarterPixels",
            0,
            rearRightQuarterPixels
        )
        assertTrue(
            "Front day-30 series must reach right edge (80%..100%), found=$frontRightEdgePixels",
            frontRightEdgePixels > 15
        )

        val combinedBmp = composeTestRule.onNodeWithTag("Att10036LightDarkAmoledRoot")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = File(att10036ScreenshotDir(), "ATT-10036_chart_light_dark_amoled.png")
        FileOutputStream(outFile).use { out -> combinedBmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
        assertTrue("ATT-10036 Light/Dark/AMOLED PNG must be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    // REQ-SEN-030.4 / TST-SEN-030.4 (ATT-10036 AC #2): German 360dp stress-locale at 1.0x and 1.3x font scale renders mm Y-axis & date X-axis without clipping or overlap
    @Test
    @Tst("TST-SEN-030.4")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1100dp-xhdpi")
    fun testWheelCircumferenceHistoryChart_de360dpFontScale13xZeroClipping_att10036() {
        val zone = ZoneId.systemDefault()
        val day0 = LocalDate.of(2026, 11, 1).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val dayMs = 86_400_000L
        val records = att10036MisalignedHistory() + listOf(
            WheelCircumferenceRecord(7, 10, day0 + 5 * dayMs, WheelPosition.UNSPECIFIED, 2116),
            WheelCircumferenceRecord(8, 10, day0 + 25 * dayMs, WheelPosition.UNSPECIFIED, 2104)
        )
        val expectedPlotData = buildWheelChartPlotData(records, locale = Locale.GERMANY)

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("Att10036De360dpRoot")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("DE 360dp (1.0x)", style = MaterialTheme.typography.titleMedium)
                        WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})

                        CompositionLocalProvider(
                            LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("DE 360dp (1.3x Font Scale)", style = MaterialTheme.typography.titleMedium)
                                WheelCircumferenceHistoryChart(historyRecords = records, onResetBaseline = {})
                            }
                        }
                    }
                }
            }
        }

        // Verify Y-axis mm labels and Start/End date labels stay strictly within 360.dp without clipping
        expectedPlotData.yAxisSpec.ticksDescending.forEach { tick ->
            val nodes = composeTestRule.onAllNodesWithText(tick.label)
            assertEquals("Y label '${tick.label}' must render in both 1.0x and 1.3x cards", 2, nodes.fetchSemanticsNodes().size)
            for (idx in 0..1) {
                val bounds = nodes[idx].getUnclippedBoundsInRoot()
                assertTrue("Y label '${tick.label}' left >= 0 (${bounds.left})", bounds.left >= 0.dp)
                assertTrue("Y label '${tick.label}' right <= 360.dp (${bounds.right})", bounds.right <= 360.dp)
            }
        }
        val startLabel = expectedPlotData.xAxisTicks.first().label
        val endLabel = expectedPlotData.xAxisTicks.last().label
        val startNodes = composeTestRule.onAllNodesWithText(startLabel)
        val endNodes = composeTestRule.onAllNodesWithText(endLabel)
        assertEquals(2, startNodes.fetchSemanticsNodes().size)
        assertEquals(2, endNodes.fetchSemanticsNodes().size)
        for (idx in 0..1) {
            val sBounds = startNodes[idx].getUnclippedBoundsInRoot()
            val eBounds = endNodes[idx].getUnclippedBoundsInRoot()
            assertTrue("X start label right (${sBounds.right}) < end label left (${eBounds.left})", sBounds.right < eBounds.left)
            assertTrue("X end label right (${eBounds.right}) <= 360.dp", eBounds.right <= 360.dp)
        }

        val bmp = composeTestRule.onNodeWithTag("Att10036De360dpRoot")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = File(att10036ScreenshotDir(), "ATT-10036_chart_de_360dp_13x.png")
        FileOutputStream(outFile).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
        assertTrue("ATT-10036 DE 360dp 1.3x PNG must be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    // REQ-SEN-030.4 / TST-SEN-030.4 (ATT-10036 AC #3 & #4): Single-timestamp centering without NaN & empty state preservation
    @Test
    @Tst("TST-SEN-030.4")
    fun testWheelCircumferenceHistoryChart_singleTimestampCenteredAndEmptyState_att10036() {
        val zone = ZoneId.systemDefault()
        val ts = LocalDate.of(2026, 11, 14).atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
        val singleTsRecords = listOf(
            WheelCircumferenceRecord(1, 10, ts, WheelPosition.FRONT, 2136),
            WheelCircumferenceRecord(2, 10, ts, WheelPosition.REAR, 2122)
        )
        val expectedPlotData = buildWheelChartPlotData(singleTsRecords, locale = Locale.getDefault())
        assertEquals(1, expectedPlotData.xAxisTicks.size)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("Att10036SingleAndEmptyRoot")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Single Timestamp (Front + Rear)", style = MaterialTheme.typography.titleMedium)
                        WheelCircumferenceHistoryChart(historyRecords = singleTsRecords, onResetBaseline = {})

                        Text("Empty History State", style = MaterialTheme.typography.titleMedium)
                        WheelCircumferenceHistoryChart(historyRecords = emptyList(), onResetBaseline = {})
                    }
                }
            }
        }

        // Single centered date label displayed
        val singleDateLabel = expectedPlotData.xAxisTicks.first().label
        composeTestRule.onNodeWithText(singleDateLabel).assertIsDisplayed()

        // Empty state card and baseline reset button preserved
        composeTestRule.onNodeWithText(context.getString(R.string.equipment_tpms_no_history)).assertIsDisplayed()
        assertEquals(
            2,
            composeTestRule.onAllNodesWithText(context.getString(R.string.equipment_tpms_reset_baseline))
                .fetchSemanticsNodes().size
        )

        // Verify plotted single-timestamp dots are horizontally centered (zero pixels in outer 0..35% and 65..100% bands)
        val plotBmp = composeTestRule.onNodeWithTag("wheel_circumference_plot_canvas")
            .captureToImage()
            .asAndroidBitmap()
        val lightPalette = TTColor.resolveWheelCircumferenceChartPalette(isDarkTheme = false)
        val frontCenter = countMatchingPixelsInXBand(plotBmp, lightPalette.front.toArgb(), 0.40f, 0.60f)
        val rearCenter = countMatchingPixelsInXBand(plotBmp, lightPalette.rear.toArgb(), 0.40f, 0.60f)
        val frontEdges = countMatchingPixelsInXBand(plotBmp, lightPalette.front.toArgb(), 0.0f, 0.35f) +
            countMatchingPixelsInXBand(plotBmp, lightPalette.front.toArgb(), 0.65f, 1.0f)
        val rearEdges = countMatchingPixelsInXBand(plotBmp, lightPalette.rear.toArgb(), 0.0f, 0.35f) +
            countMatchingPixelsInXBand(plotBmp, lightPalette.rear.toArgb(), 0.65f, 1.0f)

        assertTrue("Single-timestamp Front dot must render centered, found=$frontCenter", frontCenter > 15)
        assertTrue("Single-timestamp Rear dot must render centered, found=$rearCenter", rearCenter > 15)
        assertEquals("Single-timestamp Front dot must not drift to edges", 0, frontEdges)
        assertEquals("Single-timestamp Rear dot must not drift to edges", 0, rearEdges)

        val rootBmp = composeTestRule.onNodeWithTag("Att10036SingleAndEmptyRoot")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = File(att10036ScreenshotDir(), "ATT-10036_chart_single_and_empty.png")
        FileOutputStream(outFile).use { out -> rootBmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
        assertTrue("ATT-10036 single/empty PNG must be non-empty", outFile.exists() && outFile.length() > 1000L)
    }
}
