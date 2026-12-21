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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.power.AutoZeroState
import com.atrainingtracker.banalservice.devices.power.CrankLengthSupport
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.devices.power.PowerMeterOperationState
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class EditDevicePowerMeterCalibrationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-UI-2813.1")
    fun pedalPowerMeter_rendersCalibrationAutoZeroAndCrankLength_andDispatchesCallbacks() {
        var calibrateClicks = 0
        var appliedCrankMm: Double? = null

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                PowerMeterCalibrationSection(
                    isConnected = true,
                    snapshot = PowerMeterControlSnapshot(
                        deviceId = 1L,
                        isConnected = true,
                        offsetCompensationSupported = true,
                        crankLengthSupport = CrankLengthSupport.SUPPORTED,
                        hardwareCrankLengthMm = 172.5,
                        autoZeroState = AutoZeroState.ON,
                        operationState = PowerMeterOperationState.CalibrationSuccess(offsetValue = -28, timestampMs = 1L)
                    ),
                    persistedCrankLengthMm = 170.0,
                    onCalibrateClick = { calibrateClicks++ },
                    onApplyCrankLength = { appliedCrankMm = it }
                )
            }
        }

        composeRule.onNodeWithTag("power_meter_calibration_section").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_auto_zero_label").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_success_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Calibrated (Offset: -28)").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_crank_length_section").assertIsDisplayed()

        composeRule.onNodeWithTag("power_meter_calibrate_button").assertIsEnabled().performClick()
        assertEquals(1, calibrateClicks)

        // Seeded from live hardware 172.5 mm over persisted 170.0 mm
        composeRule.onNodeWithTag("power_meter_crank_apply_button").assertIsEnabled().performClick()
        assertEquals(172.5, appliedCrankMm!!, 1e-6)
    }

    @Test
    @Tst("TST-UI-2813.1")
    fun spiderPowerMeter_hidesCrankLengthCompletely_andShowsSemanticErrorAndDisconnectedStates() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Spider meter (e.g. Team Zwatt Zpider): UNSUPPORTED crank length + error banner
                    PowerMeterCalibrationSection(
                        isConnected = true,
                        snapshot = PowerMeterControlSnapshot(
                            deviceId = 2L,
                            isConnected = true,
                            offsetCompensationSupported = true,
                            crankLengthSupport = CrankLengthSupport.UNSUPPORTED,
                            operationState = PowerMeterOperationState.CalibrationFailure(
                                PowerMeterCalibrationError.INCORRECT_CALIBRATION_POSITION,
                                1L
                            )
                        ),
                        persistedCrankLengthMm = null,
                        onCalibrateClick = {},
                        onApplyCrankLength = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("power_meter_calibrate_button").assertIsEnabled()
        composeRule.onNodeWithTag("power_meter_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_crank_length_section").assertDoesNotExist()
        composeRule.onNodeWithTag("power_meter_crank_apply_button").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2813.1")
    fun disconnectedAndCustomValidation_disableButtonsAppropriately() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Transient link loss: UI device flag still true while snapshot.isConnected == false
                    PowerMeterCalibrationSection(
                        isConnected = true,
                        snapshot = PowerMeterControlSnapshot(
                            deviceId = 3L,
                            isConnected = false,
                            offsetCompensationSupported = false,
                            crankLengthSupport = CrankLengthSupport.SUPPORTED,
                            hardwareCrankLengthMm = 171.0
                        ),
                        persistedCrankLengthMm = 171.0,
                        onCalibrateClick = {},
                        onApplyCrankLength = {},
                        protocol = Protocol.ANT_PLUS
                    )
                }
            }
        }

        composeRule.onNodeWithTag("power_meter_calibrate_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("power_meter_connect_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_crank_apply_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("power_meter_crank_custom_input").assertIsDisplayed()
        // ANT+ upper bound is 236.5 mm: 237.0 must show error text referencing 236.5
        composeRule.onNodeWithTag("power_meter_crank_custom_input").performTextClearance()
        composeRule.onNodeWithTag("power_meter_crank_custom_input").performTextInput("237.0")
        composeRule.onNodeWithText("Enter 110.0–236.5 mm in 0.5 mm steps.").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_crank_apply_button").assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    @Tst("TST-UI-2813.3")
    fun german360dp130Pct_zeroButtonOverflow_andCapturesRule85VerificationPngs() {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.3f)) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(12.dp)
                            .testTag("att6077_de_light_capture")
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            PowerMeterCalibrationSection(
                                isConnected = true,
                                snapshot = PowerMeterControlSnapshot(
                                    deviceId = 10L,
                                    isConnected = true,
                                    offsetCompensationSupported = true,
                                    crankLengthSupport = CrankLengthSupport.SUPPORTED,
                                    hardwareCrankLengthMm = 172.5,
                                    autoZeroState = AutoZeroState.ON,
                                    operationState = PowerMeterOperationState.CalibrationSuccess(512, 1L)
                                ),
                                persistedCrankLengthMm = 172.5,
                                onCalibrateClick = {},
                                onApplyCrankLength = {}
                            )
                        }
                    }
                }
            }
        }

        val bmp = composeRule.onNodeWithTag("att6077_de_light_capture").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-6077_de_light_pedal_130pct.png"
        )
        assertTrue(out.exists() && out.length() > 0L)

        val calibrateTextLayouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Nullpunkt kalibrieren")
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action?.invoke(calibrateTextLayouts)
        assertTrue(calibrateTextLayouts.isNotEmpty())
        val calLayout = calibrateTextLayouts.first()
        assertEquals(1, calLayout.lineCount)
        assertFalse(
            "German calibrate button must not be ellipsized at 360dp/130%",
            calLayout.isLineEllipsized(0)
        )
        assertFalse(
            "German calibrate button must not overflow vertically at 360dp/130%",
            calLayout.didOverflowHeight
        )
        assertTrue(
            "German calibrate button text (${calLayout.size.width}px) must fit within button maxWidth (${calLayout.layoutInput.constraints.maxWidth}px)",
            calLayout.size.width <= calLayout.layoutInput.constraints.maxWidth
        )

        val applyTextLayouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Übernehmen")
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action?.invoke(applyTextLayouts)
        assertTrue(applyTextLayouts.isNotEmpty())
        val applyLayout = applyTextLayouts.first()
        assertEquals(1, applyLayout.lineCount)
        assertFalse("German apply button must not be ellipsized at 360dp/130%", applyLayout.isLineEllipsized(0))
        assertFalse("German apply button must not overflow vertically at 360dp/130%", applyLayout.didOverflowHeight)
        assertTrue(
            "German apply button text (${applyLayout.size.width}px) must fit within maxWidth (${applyLayout.layoutInput.constraints.maxWidth}px)",
            applyLayout.size.width <= applyLayout.layoutInput.constraints.maxWidth
        )
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
    @Tst("TST-UI-2813.3")
    fun englishDarkAndAmoled_spiderHiddenAndCalibrating_capturesRule85Png() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp)
                        .testTag("att6077_en_amoled_capture")
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Spider power meter (crank length hidden) with pedaling error
                        PowerMeterCalibrationSection(
                            isConnected = true,
                            snapshot = PowerMeterControlSnapshot(
                                deviceId = 20L,
                                isConnected = true,
                                offsetCompensationSupported = true,
                                crankLengthSupport = CrankLengthSupport.UNSUPPORTED,
                                operationState = PowerMeterOperationState.CalibrationFailure(
                                    PowerMeterCalibrationError.INCORRECT_CALIBRATION_POSITION,
                                    1L
                                )
                            ),
                            persistedCrankLengthMm = null,
                            onCalibrateClick = {},
                            onApplyCrankLength = {}
                        )
                        // Active calibrating spinner state
                        PowerMeterCalibrationSection(
                            isConnected = true,
                            snapshot = PowerMeterControlSnapshot(
                                deviceId = 21L,
                                isConnected = true,
                                offsetCompensationSupported = true,
                                crankLengthSupport = CrankLengthSupport.SUPPORTED,
                                hardwareCrankLengthMm = 175.0,
                                autoZeroState = AutoZeroState.OFF,
                                operationState = PowerMeterOperationState.Calibrating
                            ),
                            persistedCrankLengthMm = 175.0,
                            onCalibrateClick = {},
                            onApplyCrankLength = {}
                        )
                    }
                }
            }
        }

        val bmp = composeRule.onNodeWithTag("att6077_en_amoled_capture").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-6077_en_amoled_spider_and_calibrating.png"
        )
        assertTrue(out.exists() && out.length() > 0L)
    }
}
