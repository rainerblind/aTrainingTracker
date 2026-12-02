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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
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
}
