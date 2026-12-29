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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.zones.HrvZoneBandCard
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZoneRow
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
 * Rule 8.5 Visual Compose Screenshot verification for ATT-10892 (`REQ-UI-169.6`, `REQ-UI-172.2`,
 * `TST-UI-121`, `TST-UI-124`):
 *
 * Renders side-by-side **Light (`0.12f`)**, **Dark (`0.28f`)**, and **AMOLED (`0.28f`)** columns for:
 * 1. Cockpit `SensorFieldView` tiles across physiological zones (`Z1`, `Z2`, `Z3`, `Z4`, `Z5`,
 *    `Z6`, `Z7`, `W'bal`, `HRV DFA a1`) plus a neutral `showBackground = false` control tile.
 * 2. Zone Settings preview cards (`ZoneRow` Z1–Z3 and `HrvZoneBandCard` Aerobic/Threshold/Anaerobic).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h1400dp-xhdpi")
class ZoneBackgroundTintScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun resolveOutputDir(): File {
        val overridePath = System.getProperty("att.screenshot.dir")
        val dir = if (!overridePath.isNullOrBlank()) {
            File(overridePath)
        } else {
            File(System.getProperty("java.io.tmpdir"), "att_10892_screenshots")
        }
        dir.mkdirs()
        return dir
    }

    @Test
    @Tst("TST-UI-124")
    fun captureCockpitTiles_lightDarkAmoledZoneTintComparison() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(Color(0xFF666666))
                    .padding(6.dp)
                    .testTag("att_10892_cockpit_tiles"),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        CockpitZoneTilesColumn(title = "Light (0.12f)")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        CockpitZoneTilesColumn(title = "Dark (0.28f)")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        CockpitZoneTilesColumn(title = "AMOLED (0.28f)")
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att_10892_cockpit_tiles")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = File(resolveOutputDir(), "ATT-10892_cockpit_tiles_light_dark_amoled.png")
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("Cockpit tiles screenshot must exist", outFile.exists())
        assertTrue("Cockpit tiles screenshot must be non-empty", outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-124")
    fun captureSettingsZoneCards_lightDarkAmoledZoneTintComparison() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(720.dp)
                    .background(Color(0xFF666666))
                    .padding(6.dp)
                    .testTag("att_10892_settings_cards"),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsPreviewCardsColumn(title = "Light (0.12f)")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsPreviewCardsColumn(title = "Dark (0.28f)")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsPreviewCardsColumn(title = "AMOLED (0.28f)")
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att_10892_settings_cards")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = File(resolveOutputDir(), "ATT-10892_settings_cards_light_dark_amoled.png")
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("Settings cards screenshot must exist", outFile.exists())
        assertTrue("Settings cards screenshot must be non-empty", outFile.length() > 0)
    }

    @Composable
    private fun CockpitZoneTilesColumn(title: String) {
        val tintedOptions = ZoneDisplayOptions(
            showBackground = true,
            showLeftBar = true,
            showRightBar = true,
            showTextColor = false
        )
        val untintedOptions = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = true,
            showRightBar = true,
            showTextColor = false
        )

        val tileSpecs = listOf(
            Triple("HR Z1", "118", "bpm") to Pair(TTColor.Zone1, tintedOptions),
            Triple("HR Z2", "142", "bpm") to Pair(TTColor.Zone2, tintedOptions),
            Triple("HR Z3", "161", "bpm") to Pair(TTColor.Zone3, tintedOptions),
            Triple("HR Z4", "174", "bpm") to Pair(TTColor.Zone4, tintedOptions),
            Triple("HR Z5", "186", "bpm") to Pair(TTColor.Zone5, tintedOptions),
            Triple("PWR Z6", "385", "W") to Pair(TTColor.Zone6, tintedOptions),
            Triple("PWR Z7", "620", "W") to Pair(TTColor.Zone7, tintedOptions),
            Triple("DFA α1", "0.82", "") to Pair(TTColor.Zone2, tintedOptions),
            Triple("HR Z2 (Off)", "142", "bpm") to Pair(TTColor.Zone2, untintedOptions)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            tileSpecs.forEachIndexed { idx, (labelValUnit, colorAndOpts) ->
                val (label, value, unit) = labelValUnit
                val (zoneColor, opts) = colorAndOpts
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = idx + 1,
                        sensorFieldId = (idx + 1).toLong(),
                        rowNr = idx,
                        colNr = 0,
                        viewSize = ViewSize.NORMAL,
                        label = label,
                        filterDescription = if (idx == 1) "3s" else "",
                        value = value,
                        units = unit,
                        zoneColor = zoneColor,
                        zoneDisplayOptions = opts,
                        sensorType = if (label == "DFA α1") SensorType.HRV_DFA_A1 else SensorType.HR
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.height(96.dp)
                )
            }
        }
    }

    @Composable
    private fun SettingsPreviewCardsColumn(title: String) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            ZoneRow(
                zoneLabel = "Zone 1",
                minValue = 60,
                maxValue = 132,
                onMinChange = {},
                onMaxChange = {},
                minEnabled = false,
                containerColor = TTColor.Zone1
            )
            ZoneRow(
                zoneLabel = "Zone 2",
                minValue = 133,
                maxValue = 148,
                onMinChange = {},
                onMaxChange = {},
                containerColor = TTColor.Zone2
            )
            ZoneRow(
                zoneLabel = "Zone 3",
                minValue = 149,
                maxValue = 164,
                onMinChange = {},
                onMaxChange = {},
                containerColor = TTColor.Zone3
            )

            HrvZoneBandCard(
                zoneLabel = "Aerobic",
                rangeDescription = "α1 > 0.75",
                guidance = "Below AeT (VT1)",
                containerColor = TTColor.Zone2
            )
            HrvZoneBandCard(
                zoneLabel = "Threshold",
                rangeDescription = "0.50 ≤ α1 ≤ 0.75",
                guidance = "Between AeT and AnT",
                containerColor = TTColor.Zone3
            )
            HrvZoneBandCard(
                zoneLabel = "Anaerobic",
                rangeDescription = "α1 < 0.50",
                guidance = "Above AnT (VT2)",
                containerColor = TTColor.Zone4
            )
        }
    }
}
