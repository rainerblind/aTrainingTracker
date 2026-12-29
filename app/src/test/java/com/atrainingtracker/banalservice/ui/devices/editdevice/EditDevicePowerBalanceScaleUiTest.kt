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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode
import com.atrainingtracker.banalservice.ui.devices.devicedata.BikePowerFeatures
import com.atrainingtracker.banalservice.ui.devices.devicedata.PowerFeatureDisplay
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI tests & `Rule 8.5` multi-locale (`en`, `de`, `pl`) visual
 * proofs for [PowerMeterBalanceScaleSection] inside [PowerMeterSectionContent]
 * (`REQ-CON-084.5`, `TST-CON-085.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditDevicePowerBalanceScaleUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun assertSegmentedRowSingleLineNoOverflow(labelPrefix: String) {
        val rowBounds = composeRule.onNodeWithTag("power_meter_balance_scale_row").getUnclippedBoundsInRoot()
        val buttonNodes = listOf(
            "power_meter_balance_scale_auto",
            "power_meter_balance_scale_half",
            "power_meter_balance_scale_one"
        ).map { tag ->
            StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                node = composeRule.onNodeWithTag(tag, useUnmergedTree = true),
                label = "$labelPrefix/$tag",
                containerBounds = rowBounds
            )
        }
        StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
            nodes = buttonNodes,
            label = "$labelPrefix/uniform_height"
        )
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
    @Tst("TST-CON-085.4")
    fun bleBalanceSupportedShowsSegmentedSelectorAndDispatchesCallbacks_whileAntAndNonBalanceHideIt_tstCon085_4() {
        val selectedEvents = mutableListOf<BlePowerBalanceScaleMode>()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                var currentMode by remember { mutableStateOf(BlePowerBalanceScaleMode.AUTO) }
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp)
                        .testTag("att10989_en_light_panel"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "ZW73-59847 (BLE, Balance supported)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    PowerMeterSectionContent(
                        protocol = Protocol.BLUETOOTH_LE,
                        features = BikePowerFeatures(
                            pedalPowerBalanceSupported = true,
                            crankRevolutionDataSupported = true,
                            powerBalanceScaleMode = currentMode
                        ),
                        displayFeatures = listOf(
                            PowerFeatureDisplay("• Instantaneous Power", false),
                            PowerFeatureDisplay("• Crank Revolution Data", false),
                            PowerFeatureDisplay("• Pedal Power Balance", false)
                        ),
                        onPowerBalanceScaleModeSelected = { next ->
                            currentMode = next
                            selectedEvents.add(next)
                        }
                    )
                    HorizontalDivider()
                    Text(
                        text = "ANT+ Power Meter (hidden)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    PowerMeterSectionContent(
                        protocol = Protocol.ANT_PLUS,
                        features = BikePowerFeatures(pedalPowerBalanceSupported = true),
                        displayFeatures = listOf(
                            PowerFeatureDisplay("• Instantaneous Power", false),
                            PowerFeatureDisplay("• Pedal Power Balance", false)
                        ),
                        onPowerBalanceScaleModeSelected = {}
                    )
                    HorizontalDivider()
                    Text(
                        text = "BLE Single-Sided (no balance, hidden)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    PowerMeterSectionContent(
                        protocol = Protocol.BLUETOOTH_LE,
                        features = BikePowerFeatures(pedalPowerBalanceSupported = false),
                        displayFeatures = listOf(PowerFeatureDisplay("• Instantaneous Power", false)),
                        onPowerBalanceScaleModeSelected = {}
                    )
                }
            }
        }

        // Only the BLE+balance section renders the segmented row
        composeRule.onNodeWithTag("power_meter_balance_scale_section").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_balance_scale_auto").assertIsSelected()
        assertSegmentedRowSingleLineNoOverflow("en-light")

        composeRule.onNodeWithTag("power_meter_balance_scale_one").performClick()
        composeRule.onNodeWithTag("power_meter_balance_scale_one").assertIsSelected()
        composeRule.onNodeWithTag("power_meter_balance_scale_half").performClick()
        composeRule.onNodeWithTag("power_meter_balance_scale_half").assertIsSelected()
        composeRule.onNodeWithTag("power_meter_balance_scale_auto").performClick()
        composeRule.onNodeWithTag("power_meter_balance_scale_auto").assertIsSelected()
        assertEquals(
            listOf(
                BlePowerBalanceScaleMode.ONE_PERCENT,
                BlePowerBalanceScaleMode.HALF_PERCENT,
                BlePowerBalanceScaleMode.AUTO
            ),
            selectedEvents
        )

        val bmp = composeRule.onNodeWithTag("att10989_en_light_panel").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-10989_en_light_balance_scale.png"
        )
        assertTrue(out.exists() && out.length() > 0L)
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    @Tst("TST-CON-085.4")
    fun germanStressLocale130PctFontScaleLight_rendersSingleLineSegmentedButtonsCleanly_tstCon085_4() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.30f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(16.dp)
                            .testTag("att10989_de_light_130")
                    ) {
                        PowerMeterBalanceScaleSection(
                            selectedMode = BlePowerBalanceScaleMode.AUTO,
                            onModeSelected = {}
                        )
                    }
                }
            }
        }

        assertSegmentedRowSingleLineNoOverflow("de-light-130")

        val bmp = composeRule.onNodeWithTag("att10989_de_light_130").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-10989_de_light_130_balance_scale.png"
        )
        assertTrue(out.exists() && out.length() > 0L)
    }

    @Test
    @Config(qualifiers = "pl-rPL-w360dp-h800dp-xhdpi")
    @Tst("TST-CON-085.4")
    fun polishStressLocale130PctFontScaleDark_rendersSingleLineSegmentedButtonsCleanly_tstCon085_4() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.30f)
            ) {
                ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(16.dp)
                            .testTag("att10989_pl_dark_130")
                    ) {
                        PowerMeterBalanceScaleSection(
                            selectedMode = BlePowerBalanceScaleMode.ONE_PERCENT,
                            onModeSelected = {}
                        )
                    }
                }
            }
        }

        assertSegmentedRowSingleLineNoOverflow("pl-dark-130")

        val bmp = composeRule.onNodeWithTag("att10989_pl_dark_130").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-10989_pl_dark_130_balance_scale.png"
        )
        assertTrue(out.exists() && out.length() > 0L)
    }
}
