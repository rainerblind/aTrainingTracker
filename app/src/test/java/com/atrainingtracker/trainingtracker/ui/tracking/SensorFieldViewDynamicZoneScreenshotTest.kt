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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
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
 * Rule 8.5 Visual Compose Screenshot verification for ATT-7761 (TST-TRK-082.4, REQ-TRK-082.4).
 *
 * Captures Light and Dark/AMOLED rendering across:
 * - HR 5-zone Dynamic Zone sparkline (showTextColor = false)
 * - Power 7-zone Dynamic Zone sparkline reaching Zone 7 (dark-surface contrast fallback)
 * - HRV DFA alpha 1 3-zone inverted polarity Dynamic Zone sparkline
 * - Decoupled fixed Crimson sparkline with showTextColor = true (Zone 4 text)
 * - Placeholder (dashed) and flat-line fallback tiles
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp-xhdpi")
class SensorFieldViewDynamicZoneScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testCaptureDynamicZoneSparklineComparisonScreenshot() {
        // TST-TRK-082
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("dynamic_zone_sparkline_comparison"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        DynamicZoneTileColumn(title = "Light Theme")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = Color.Black,
                        modifier = Modifier.weight(1f)
                    ) {
                        DynamicZoneTileColumn(title = "Dark / AMOLED")
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("dynamic_zone_sparkline_comparison")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-7761_dynamic_zone_sparkline.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("Screenshot must exist", outFile.exists())
        assertTrue("Screenshot size must be > 0", outFile.length() > 0)
    }

    /**
     * Rule 8.5 Visual Compose Screenshot verification for ATT-9726 (TST-UI-379, TST-TRK-082):
     * Captures Light and Dark/AMOLED rendering of:
     * 1. W'bal at 86%-95% (17.2-19.0 kJ / 20.0 kJ) with fixed 0-100% Y-axis (trace in upper band, Zone1 Lime)
     * 2. W'bal full 5-zone depletion (19 -> 13 -> 7 -> 3.5 -> 1.0 kJ) showing Zone1..Zone5 + warning border
     * 3. All 5 WPrimeBatteryGaugeBar tiers (90% Lime, 65% Green, 35% Orange, 18% Red, 5% Violet)
     * 4. EditSensorFieldDialog DYNAMIC_ZONE 5-zone preview sparkline for W_PRIME_BAL
     */
    @Test
    fun testCaptureAtt9726WPrimeFiveZoneAndSparklineScreenshot() {
        // TST-TRK-082 / TST-UI-379 / ATT-9726
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("att_9726_wprime_comparison"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        WPrimeFiveZoneColumn(title = "Light Theme — W'bal 5-Zone & Fixed Y")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = Color.Black,
                        modifier = Modifier.weight(1f)
                    ) {
                        WPrimeFiveZoneColumn(title = "Dark / AMOLED — W'bal 5-Zone & Fixed Y")
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att_9726_wprime_comparison")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9726_wprime_sparkline_preview.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("ATT-9726 screenshot must exist", outFile.exists())
        assertTrue("ATT-9726 screenshot size must be > 0", outFile.length() > 0)
    }

    /**
     * Rule 8.5 Visual Compose Screenshot verification for ATT-10891 (TST-TRK-082.4, REQ-TRK-082.2.11):
     * Captures Light & Dark/AMOLED proof demonstrating:
     * 1. HR minVal == cutoff (148..155 bpm on [136,148,160,172]): solid Z3 Orange curve with crisp bottom edge (zero green smear)
     * 2. HR aged-out continuity (149..155 bpm): visually identical Z3 Orange (zero sudden color snap)
     * 3. HR Z1+Z2 (130..145 bpm) alongside canonical Z1 (#7FFF00) / Z2 (#008000) / Z3 (#FFA500) swatches (Rule 8.5 parity)
     * 4. W'bal maxVal == cutoff (12..16 kJ, exclusiveUpperCutoffs) & DFA alpha 1 maxVal == t2 (0.35..0.50, invertedPolarity)
     */
    @Test
    fun testCaptureAtt10891BoundarySparklineAndPaletteParityScreenshot() {
        // TST-TRK-082 / ATT-10891
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("att_10891_boundary_comparison"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        BoundarySparklineColumn(title = "Light — ATT-10891 Boundary Fix")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = Color.Black,
                        modifier = Modifier.weight(1f)
                    ) {
                        BoundarySparklineColumn(title = "Dark/AMOLED — ATT-10891 Boundary Fix")
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att_10891_boundary_comparison")
            .captureToImage()
            .asAndroidBitmap()

        val configuredOut = System.getProperty("att10891.screenshot.out")
        val outFile = if (!configuredOut.isNullOrBlank()) {
            File(configuredOut)
        } else {
            File(System.getProperty("java.io.tmpdir"), "ATT-10891_boundary_sparkline.png")
        }
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("ATT-10891 screenshot must exist", outFile.exists())
        assertTrue("ATT-10891 screenshot size must be > 0", outFile.length() > 0)
        assertTrue("ATT-10891 screenshot must render non-trivial bitmap", bmp.width > 0 && bmp.height > 0)
    }

    @Composable
    private fun BoundarySparklineColumn(title: String) {
        val hrBikeThresholds = SparklineZoneThresholds(
            cutoffs = listOf(136f, 148f, 160f, 172f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )
        val wPrimeThresholds = SparklineZoneThresholds(
            cutoffs = listOf(2.0f, 5.0f, 10.0f, 16.0f),
            zoneColors = listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1),
            invertedPolarity = false,
            exclusiveUpperCutoffs = true
        )
        val dfaThresholds = SparklineZoneThresholds(
            cutoffs = listOf(0.50f, 0.75f),
            zoneColors = listOf(TTColor.Zone4, TTColor.Zone3, TTColor.Zone2),
            invertedPolarity = true
        )
        val plainOptions = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = false,
            showRightBar = false,
            showTextColor = false
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            // 1. AC1: HR minVal == cutoff (148f -> Z2 cutoff, rest 149..155f in Z3 Orange)
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 201,
                    sensorFieldId = 201,
                    rowNr = 0,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "HR min==148 (Z2/Z3 Edge)",
                    filterDescription = "300s",
                    value = "154",
                    units = "bpm",
                    zoneColor = TTColor.Zone3,
                    zoneDisplayOptions = plainOptions,
                    sensorType = SensorType.HR,
                    showGraph = true,
                    sparklineSamples = listOf(148f, 150f, 152f, 154f, 155f, 153f, 151f, 154f),
                    sparklineSpanSeconds = 300,
                    graphColor = "DYNAMIC_ZONE",
                    sparklineZoneThresholds = hrBikeThresholds
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(132.dp)
            )

            // 2. AC1 continuity: 148 aged out (149..155f solid Z3 Orange — no sudden snap)
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 202,
                    sensorFieldId = 202,
                    rowNr = 1,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "HR 149–155 (Post-Age-Out)",
                    filterDescription = "300s",
                    value = "154",
                    units = "bpm",
                    zoneColor = TTColor.Zone3,
                    zoneDisplayOptions = plainOptions,
                    sensorType = SensorType.HR,
                    showGraph = true,
                    sparklineSamples = listOf(149f, 150f, 152f, 154f, 155f, 153f, 151f, 154f),
                    sparklineSpanSeconds = 300,
                    graphColor = "DYNAMIC_ZONE",
                    sparklineZoneThresholds = hrBikeThresholds
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(132.dp)
            )

            // 3. Rule 8.5 Cross-Element Palette Parity: Z1+Z2 sparkline + canonical legend swatches
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 203,
                    sensorFieldId = 203,
                    rowNr = 2,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "HR Z1+Z2 Parity (130–145)",
                    filterDescription = "300s",
                    value = "142",
                    units = "bpm",
                    zoneColor = TTColor.Zone2,
                    zoneDisplayOptions = plainOptions,
                    sensorType = SensorType.HR,
                    showGraph = true,
                    sparklineSamples = listOf(130f, 133f, 136f, 139f, 142f, 145f, 141f, 142f),
                    sparklineSpanSeconds = 300,
                    graphColor = "DYNAMIC_ZONE",
                    sparklineZoneThresholds = hrBikeThresholds
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(132.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    "Z1 #7FFF00" to TTColor.Zone1,
                    "Z2 #008000" to TTColor.Zone2,
                    "Z3 #FFA500" to TTColor.Zone3
                ).forEach { (label, swatch) ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .height(14.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(swatch)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4. AC2 symmetric boundaries side-by-side: W'bal maxVal==16 (exclusiveUpper) & DFA maxVal==0.50 (inverted)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 204,
                        sensorFieldId = 204,
                        rowNr = 3,
                        colNr = 0,
                        viewSize = ViewSize.SMALL,
                        label = "W'bal max==16",
                        filterDescription = "Inst.",
                        value = "13.5",
                        units = "kJ",
                        zoneColor = TTColor.Zone2,
                        zoneDisplayOptions = plainOptions,
                        sensorType = SensorType.W_PRIME_BAL,
                        showGraph = true,
                        sparklineSamples = listOf(16.0f, 15.2f, 14.5f, 13.8f, 12.0f, 13.5f),
                        sparklineSpanSeconds = 300,
                        graphColor = "DYNAMIC_ZONE",
                        sparklineZoneThresholds = wPrimeThresholds
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).height(124.dp)
                )
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 205,
                        sensorFieldId = 205,
                        rowNr = 3,
                        colNr = 1,
                        viewSize = ViewSize.SMALL,
                        label = "DFA max==0.50",
                        filterDescription = "Live",
                        value = "0.41",
                        units = "",
                        zoneColor = TTColor.Zone4,
                        zoneDisplayOptions = plainOptions,
                        sensorType = SensorType.HRV_DFA_A1,
                        showGraph = true,
                        sparklineSamples = listOf(0.50f, 0.46f, 0.42f, 0.35f, 0.39f, 0.41f),
                        sparklineSpanSeconds = 300,
                        graphColor = "DYNAMIC_ZONE",
                        sparklineZoneThresholds = dfaThresholds
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).height(124.dp)
                )
            }
        }
    }

    @Composable
    private fun WPrimeFiveZoneColumn(title: String) {
        val wPrimeThresholds = SparklineZoneThresholds(
            cutoffs = listOf(2.0f, 5.0f, 10.0f, 16.0f),
            zoneColors = listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1),
            invertedPolarity = false,
            exclusiveUpperCutoffs = true
        )
        val plainOptions = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = false,
            showRightBar = false,
            showTextColor = false
        )
        val now = 10_000L

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            // 1. Fixed 0-100% Y-axis: 86%-95% stays near the TOP (not touching bottom!)
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 101,
                    sensorFieldId = 101,
                    rowNr = 0,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "W'bal (86–95% Fixed Y)",
                    filterDescription = "Inst.",
                    value = "17.2",
                    units = "kJ",
                    zoneColor = Color.Transparent,
                    zoneDisplayOptions = plainOptions,
                    wPrimeBatteryState = WPrimeBatteryMath.calculateBatteryState(17.2, 20.0, now, now),
                    sensorType = SensorType.W_PRIME_BAL,
                    showBar = true,
                    showGraph = true,
                    sparklineSamples = listOf(19.0f, 18.8f, 18.5f, 18.2f, 17.8f, 17.5f, 17.2f),
                    sparklineSpanSeconds = 300,
                    graphColor = "DYNAMIC_ZONE",
                    sparklineZoneThresholds = wPrimeThresholds,
                    sparklineYAxisMin = 0f,
                    sparklineYAxisMax = 20f
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(150.dp)
            )

            // 2. Full 5-zone depletion (95% -> 5%) + warning border (<25%)
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 102,
                    sensorFieldId = 102,
                    rowNr = 1,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "W'bal (5-Zone Depletion)",
                    filterDescription = "Inst.",
                    value = "1.0",
                    units = "kJ",
                    zoneColor = Color.Transparent,
                    zoneDisplayOptions = plainOptions,
                    wPrimeBatteryState = WPrimeBatteryMath.calculateBatteryState(1.0, 20.0, now, now),
                    sensorType = SensorType.W_PRIME_BAL,
                    showBar = true,
                    showGraph = true,
                    sparklineSamples = listOf(19.0f, 16.5f, 13.0f, 9.5f, 7.0f, 4.5f, 3.0f, 1.5f, 1.0f),
                    sparklineSpanSeconds = 300,
                    graphColor = "DYNAMIC_ZONE",
                    sparklineZoneThresholds = wPrimeThresholds,
                    sparklineYAxisMin = 0f,
                    sparklineYAxisMax = 20f
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(150.dp)
            )

            // 3. All 5 Battery Gauge Bar Tiers (90%, 65%, 35%, 18%, 5%)
            Text(
                text = "5-Zone Battery Scale (Z1..Z5)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            listOf(18.0, 13.0, 7.0, 3.5, 1.0).forEach { kj ->
                com.atrainingtracker.trainingtracker.ui.components.WPrimeBatteryGaugeBar(
                    state = WPrimeBatteryMath.calculateBatteryState(kj, 20.0, now, now),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 4. EditSensorFieldDialog 5-Zone Preview Sparkline
            Text(
                text = "EditSensorFieldDialog Preview (DYNAMIC_ZONE)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SensorSparklineView(
                samples = DEFAULT_PREVIEW_SPARKLINE_SAMPLES,
                spanSeconds = 300,
                zoneThresholds = resolvePreviewSparklineZoneThresholds(SensorType.W_PRIME_BAL, "DYNAMIC_ZONE"),
                invertYAxis = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            )
        }
    }

    @Composable
    private fun DynamicZoneTileColumn(title: String) {
        val hrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(132f, 145f, 158f, 171f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )
        val pwrThresholds = SparklineZoneThresholds(
            cutoffs = listOf(149f, 203f, 243f, 284f, 324f, 405f),
            zoneColors = listOf(
                TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4,
                TTColor.Zone5, TTColor.Zone6, TTColor.Zone7
            )
        )
        val dfaThresholds = SparklineZoneThresholds(
            cutoffs = listOf(0.50f, 0.75f),
            zoneColors = listOf(TTColor.Zone4, TTColor.Zone3, TTColor.Zone2),
            invertedPolarity = true
        )
        val plainOptions = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = false,
            showRightBar = false,
            showTextColor = false
        )
        val textZoneOnlyOptions = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = false,
            showRightBar = false,
            showTextColor = true
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            // 1. HR 5-Zone Dynamic Sparkline (showTextColor = false)
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 1,
                    sensorFieldId = 1,
                    rowNr = 0,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "HR (Dynamic Z1-5)",
                    filterDescription = "Inst.",
                    value = "175",
                    units = "bpm",
                    zoneColor = TTColor.Zone5,
                    zoneDisplayOptions = plainOptions,
                    sensorType = SensorType.HR,
                    showGraph = true,
                    sparklineSamples = listOf(124f, 134f, 147f, 160f, 175f, 168f, 176f),
                    sparklineSpanSeconds = 300,
                    graphColor = "DYNAMIC_ZONE",
                    sparklineZoneThresholds = hrThresholds
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(132.dp)
            )

            // 2. Power 7-Zone Dynamic Sparkline reaching Zone 7
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 2,
                    sensorFieldId = 2,
                    rowNr = 1,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "Power (Dynamic Z1-7)",
                    filterDescription = "3s",
                    value = "430",
                    units = "W",
                    zoneColor = TTColor.Zone7,
                    zoneDisplayOptions = plainOptions,
                    sensorType = SensorType.POWER,
                    showGraph = true,
                    sparklineSamples = listOf(130f, 190f, 250f, 305f, 360f, 430f),
                    sparklineSpanSeconds = 300,
                    graphColor = "DYNAMIC_ZONE",
                    sparklineZoneThresholds = pwrThresholds
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(132.dp)
            )

            // 3. HRV DFA alpha 1 (inverted polarity: >0.75 Green bottom .. <0.50 Red top, ATT-8436)
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 3,
                    sensorFieldId = 3,
                    rowNr = 2,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "DFA alpha 1 (Inverted)",
                    filterDescription = "Live",
                    value = "0.42",
                    units = "",
                    zoneColor = TTColor.Zone4,
                    zoneDisplayOptions = plainOptions,
                    sensorType = SensorType.HRV_DFA_A1,
                    showGraph = true,
                    sparklineSamples = listOf(0.95f, 0.82f, 0.68f, 0.54f, 0.42f),
                    sparklineSpanSeconds = 300,
                    graphColor = "DYNAMIC_ZONE",
                    sparklineZoneThresholds = dfaThresholds
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(132.dp)
            )

            // 4. Decoupled Fixed Crimson Sparkline with showTextColor = true (Zone 4 text)
            SensorFieldView(
                fieldState = SensorFieldState(
                    configHash = 4,
                    sensorFieldId = 4,
                    rowNr = 3,
                    colNr = 0,
                    viewSize = ViewSize.NORMAL,
                    label = "HR (Fixed Crimson + Z4 Text)",
                    filterDescription = "Inst.",
                    value = "164",
                    units = "bpm",
                    zoneColor = TTColor.Zone4,
                    zoneDisplayOptions = textZoneOnlyOptions,
                    sensorType = SensorType.HR,
                    showGraph = true,
                    sparklineSamples = listOf(140f, 152f, 160f, 164f, 158f, 165f),
                    sparklineSpanSeconds = 300,
                    graphColor = "CRIMSON"
                ),
                screenMode = ScreenMode.TRACKING,
                modifier = Modifier.height(132.dp)
            )

            // 5 & 6. Placeholder & Flat-line fallbacks side-by-side
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 5,
                        sensorFieldId = 5,
                        rowNr = 4,
                        colNr = 0,
                        viewSize = ViewSize.SMALL,
                        label = "Placeholder",
                        filterDescription = "",
                        value = "--",
                        units = "bpm",
                        zoneColor = Color.Transparent,
                        zoneDisplayOptions = plainOptions,
                        sensorType = SensorType.HR,
                        showGraph = true,
                        sparklineSamples = emptyList(),
                        graphColor = "DYNAMIC_ZONE",
                        sparklineZoneThresholds = hrThresholds
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).height(116.dp)
                )
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 6,
                        sensorFieldId = 6,
                        rowNr = 4,
                        colNr = 1,
                        viewSize = ViewSize.SMALL,
                        label = "Flat Line Z3",
                        filterDescription = "",
                        value = "150",
                        units = "bpm",
                        zoneColor = TTColor.Zone3,
                        zoneDisplayOptions = plainOptions,
                        sensorType = SensorType.HR,
                        showGraph = true,
                        sparklineSamples = listOf(150f, 150f, 150f),
                        sparklineSpanSeconds = 60,
                        graphColor = "DYNAMIC_ZONE",
                        sparklineZoneThresholds = hrThresholds
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).height(116.dp)
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
