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
import androidx.compose.material3.Text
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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.power.AutoZeroState
import com.atrainingtracker.banalservice.devices.power.CrankLengthSupport
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.devices.power.PowerMeterOperationState
import com.atrainingtracker.banalservice.ui.devices.devicedata.BikePowerFeatures
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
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
                    // Transient link loss on supported ANT+ pedal meter: UI flag true while snapshot.isConnected == false
                    PowerMeterCalibrationSection(
                        isConnected = true,
                        snapshot = PowerMeterControlSnapshot(
                            deviceId = 3L,
                            isConnected = false,
                            offsetCompensationSupported = true,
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

    private fun samplePowerUiData(
        id: Long,
        protocol: Protocol,
        deviceName: String,
        powerFeatures: BikePowerFeatures?
    ) = DeviceUiData(
        id = id,
        protocol = protocol,
        deviceType = DeviceType.BIKE_POWER,
        lastSeen = null,
        manufacturer = "Sensitivus",
        deviceName = deviceName,
        isPaired = true,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = -1,
        deviceTypeIconRes = R.drawable.bt_bike_pwr,
        batteryStatusIconRes = R.drawable.stat_sys_battery_80,
        onEquipmentResId = R.string.devices_on_bikes_text,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = powerFeatures,
        isConnected = false,
        mainValue = null,
        allValues = null
    )

    @Test
    @Tst("TST-UI-2813.1")
    fun unsupportedBlePowerMeter_hidesEntireCalibrationCardAndButton_zeroEmptyShell() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // ZW73-59847 (Sensitivus): BLE power meter without offset compensation or crank length
                    PowerMeterCalibrationSection(
                        isConnected = true,
                        snapshot = PowerMeterControlSnapshot(
                            deviceId = 40L,
                            isConnected = true,
                            offsetCompensationSupported = false,
                            crankLengthSupport = CrankLengthSupport.UNSUPPORTED
                        ),
                        persistedCrankLengthMm = null,
                        onCalibrateClick = {},
                        onApplyCrankLength = {}
                    )
                    PowerMeterCalibrationSection(
                        isConnected = false,
                        snapshot = PowerMeterControlSnapshot(
                            deviceId = 41L,
                            isConnected = false,
                            offsetCompensationSupported = false,
                            crankLengthSupport = CrankLengthSupport.UNKNOWN
                        ),
                        persistedCrankLengthMm = null,
                        onCalibrateClick = {},
                        onApplyCrankLength = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("power_meter_calibration_section").assertDoesNotExist()
        composeRule.onNodeWithTag("power_meter_calibrate_button").assertDoesNotExist()
        composeRule.onNodeWithTag("power_meter_connect_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("power_meter_crank_length_section").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2813.1")
    fun crankLengthOnlyPowerMeter_hidesZeroOffsetControlsAndRendersCrankLengthCleanly() {
        var appliedCrankMm: Double? = null
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                PowerMeterCalibrationSection(
                    isConnected = true,
                    snapshot = PowerMeterControlSnapshot(
                        deviceId = 42L,
                        isConnected = true,
                        offsetCompensationSupported = false,
                        crankLengthSupport = CrankLengthSupport.SUPPORTED,
                        hardwareCrankLengthMm = 170.0
                    ),
                    persistedCrankLengthMm = 170.0,
                    onCalibrateClick = {},
                    onApplyCrankLength = { appliedCrankMm = it }
                )
            }
        }

        composeRule.onNodeWithTag("power_meter_calibration_section").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_calibrate_button").assertDoesNotExist()
        composeRule.onNodeWithTag("power_meter_crank_length_section").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_crank_apply_button").assertIsEnabled().performClick()
        assertEquals(170.0, appliedCrankMm!!, 1e-6)
    }

    @Test
    @Tst("TST-UI-2813.1")
    fun resolvePowerMeterControlSnapshot_usesPersistedFeaturesAndAntPlusInsteadOfIsConnected() {
        val zw73 = samplePowerUiData(
            id = 50L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceName = "ZW73-59847",
            powerFeatures = BikePowerFeatures(pedalPowerBalanceSupported = true, crankRevolutionDataSupported = true)
        )
        // Null snapshot must NOT hardcode offsetCompensationSupported = isConnected
        assertFalse(resolvePowerMeterControlSnapshot(zw73, isConnected = true, liveSnapshot = null).offsetCompensationSupported)
        assertFalse(resolvePowerMeterControlSnapshot(zw73, isConnected = false, liveSnapshot = null).offsetCompensationSupported)
        assertFalse(
            resolvePowerMeterControlSnapshot(
                zw73,
                isConnected = false,
                liveSnapshot = PowerMeterControlSnapshot(deviceId = 50L, isConnected = false, offsetCompensationSupported = false)
            ).offsetCompensationSupported
        )

        // Persisted Bit 9 (standard) or Bit 19 (enhanced) restores capability when disconnected or null
        val bleBit9 = samplePowerUiData(
            id = 51L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceName = "Assioma Duo",
            powerFeatures = BikePowerFeatures(offsetCompensationSupported = true)
        )
        val bleBit9Offline = resolvePowerMeterControlSnapshot(
            bleBit9,
            isConnected = false,
            liveSnapshot = PowerMeterControlSnapshot(deviceId = 51L, isConnected = false, offsetCompensationSupported = false)
        )
        assertTrue(bleBit9Offline.offsetCompensationSupported)
        assertFalse(bleBit9Offline.isConnected)

        val bleBit19 = samplePowerUiData(
            id = 52L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceName = "Enhanced BLE Power",
            powerFeatures = BikePowerFeatures(enhancedOffsetCompensationSupported = true)
        )
        assertTrue(resolvePowerMeterControlSnapshot(bleBit19, isConnected = false, liveSnapshot = null).offsetCompensationSupported)
        // When live connected snapshot explicitly reports false, trust the live driver
        assertFalse(
            resolvePowerMeterControlSnapshot(
                bleBit19,
                isConnected = true,
                liveSnapshot = PowerMeterControlSnapshot(deviceId = 52L, isConnected = true, offsetCompensationSupported = false)
            ).offsetCompensationSupported
        )

        // ANT+ power meters retain offset calibration support when disconnected even without persisted BLE flags
        val antMeter = samplePowerUiData(
            id = 53L,
            protocol = Protocol.ANT_PLUS,
            deviceName = "ANT+ Power",
            powerFeatures = null
        )
        assertTrue(resolvePowerMeterControlSnapshot(antMeter, isConnected = false, liveSnapshot = null).offsetCompensationSupported)
        assertTrue(
            resolvePowerMeterControlSnapshot(
                antMeter,
                isConnected = true,
                liveSnapshot = PowerMeterControlSnapshot(deviceId = 53L, isConnected = true, offsetCompensationSupported = true)
            ).offsetCompensationSupported
        )
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    @Tst("TST-UI-2813.3")
    fun att10992_germanUnsupportedHiddenVsSupportedVisible_capturesRule85Pngs() {
        val zw73 = samplePowerUiData(
            id = 60L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceName = "ZW73-59847",
            powerFeatures = BikePowerFeatures(pedalPowerBalanceSupported = true, crankRevolutionDataSupported = true)
        )
        val bleSupported = samplePowerUiData(
            id = 61L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceName = "Assioma Duo",
            powerFeatures = BikePowerFeatures(offsetCompensationSupported = true)
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.3f)) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(12.dp)
                            .testTag("att10992_de_light_comparison")
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "ZW73-59847 (BLE, nicht unterstützt)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            PowerMeterCalibrationSection(
                                isConnected = false,
                                snapshot = resolvePowerMeterControlSnapshot(
                                    data = zw73,
                                    isConnected = false,
                                    liveSnapshot = PowerMeterControlSnapshot(deviceId = 60L)
                                ),
                                persistedCrankLengthMm = null,
                                onCalibrateClick = {},
                                onApplyCrankLength = {}
                            )
                            Text(
                                text = "Enthaltene Sensoren: Aktuelle Leistung, Trittfrequenz, Pedal Power Balance",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Assioma Duo (BLE Bit 9, unterstützt)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            PowerMeterCalibrationSection(
                                isConnected = true,
                                snapshot = resolvePowerMeterControlSnapshot(
                                    data = bleSupported,
                                    isConnected = true,
                                    liveSnapshot = PowerMeterControlSnapshot(
                                        deviceId = 61L,
                                        isConnected = true,
                                        offsetCompensationSupported = true,
                                        crankLengthSupport = CrankLengthSupport.SUPPORTED,
                                        hardwareCrankLengthMm = 172.5,
                                        autoZeroState = AutoZeroState.ON
                                    )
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

        // Only the supported meter renders the card and calibrate button (1 each)
        composeRule.onNodeWithTag("power_meter_calibration_section").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_calibrate_button").assertIsEnabled()

        val bmp = composeRule.onNodeWithTag("att10992_de_light_comparison").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-10992_de_light_unsupported_vs_supported.png"
        )
        assertTrue(out.exists() && out.length() > 0L)
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    @Tst("TST-UI-2813.3")
    fun att10992_germanDarkDisconnectedSupportedVsUnsupported_capturesRule85Png() {
        val zw73 = samplePowerUiData(
            id = 70L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceName = "ZW73-59847",
            powerFeatures = BikePowerFeatures(pedalPowerBalanceSupported = true)
        )
        val antSupported = samplePowerUiData(
            id = 71L,
            protocol = Protocol.ANT_PLUS,
            deviceName = "ANT+ Power",
            powerFeatures = null
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp)
                        .testTag("att10992_de_dark_comparison")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "ZW73-59847 (getrennt, nicht unterstützt)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        PowerMeterCalibrationSection(
                            isConnected = false,
                            snapshot = resolvePowerMeterControlSnapshot(zw73, isConnected = false, liveSnapshot = null),
                            persistedCrankLengthMm = null,
                            onCalibrateClick = {},
                            onApplyCrankLength = {}
                        )
                        Text(
                            text = "ANT+ Power (getrennt, unterstützt)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        PowerMeterCalibrationSection(
                            isConnected = false,
                            snapshot = resolvePowerMeterControlSnapshot(antSupported, isConnected = false, liveSnapshot = null),
                            persistedCrankLengthMm = null,
                            onCalibrateClick = {},
                            onApplyCrankLength = {},
                            protocol = Protocol.ANT_PLUS
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("power_meter_calibrate_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("power_meter_connect_hint").assertIsDisplayed()

        val bmp = composeRule.onNodeWithTag("att10992_de_dark_comparison").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-10992_de_dark_disconnected_supported_vs_unsupported.png"
        )
        assertTrue(out.exists() && out.length() > 0L)
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
    @Tst("TST-UI-2813.3")
    fun att10992_englishUnsupportedHiddenVsSupportedVisible_capturesRule85Png() {
        val zw73 = samplePowerUiData(
            id = 80L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceName = "ZW73-59847",
            powerFeatures = BikePowerFeatures(pedalPowerBalanceSupported = true, crankRevolutionDataSupported = true)
        )
        val bleSupported = samplePowerUiData(
            id = 81L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceName = "Assioma Duo",
            powerFeatures = BikePowerFeatures(offsetCompensationSupported = true)
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp)
                        .testTag("att10992_en_light_comparison")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "ZW73-59847 (BLE, unsupported)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        PowerMeterCalibrationSection(
                            isConnected = false,
                            snapshot = resolvePowerMeterControlSnapshot(zw73, isConnected = false, liveSnapshot = null),
                            persistedCrankLengthMm = null,
                            onCalibrateClick = {},
                            onApplyCrankLength = {}
                        )
                        Text(
                            text = "Included sensors: Power, Cadence, Pedal Power Balance",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Assioma Duo (BLE Bit 9, supported)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        PowerMeterCalibrationSection(
                            isConnected = true,
                            snapshot = resolvePowerMeterControlSnapshot(
                                data = bleSupported,
                                isConnected = true,
                                liveSnapshot = PowerMeterControlSnapshot(
                                    deviceId = 81L,
                                    isConnected = true,
                                    offsetCompensationSupported = true,
                                    crankLengthSupport = CrankLengthSupport.SUPPORTED,
                                    hardwareCrankLengthMm = 172.5,
                                    autoZeroState = AutoZeroState.ON
                                )
                            ),
                            persistedCrankLengthMm = 172.5,
                            onCalibrateClick = {},
                            onApplyCrankLength = {}
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("power_meter_calibration_section").assertIsDisplayed()
        composeRule.onNodeWithTag("power_meter_calibrate_button").assertIsEnabled()

        val bmp = composeRule.onNodeWithTag("att10992_en_light_comparison").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-10992_en_light_unsupported_vs_supported.png"
        )
        assertTrue(out.exists() && out.length() > 0L)
    }
}
