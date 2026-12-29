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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.SimpleSensorData
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.devices.power.PowerMeterOperationState
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.ui.devices.devicedata.BikePowerFeatures
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.repositories.DeviceTelemetry
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.LocationCalibrationStatus
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.TrackingSensorStatusBar
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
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
class SensorSourceDialogPowerCalibrationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePowerDevice(id: Long = 101L) = DeviceUiData(
        id = id,
        protocol = Protocol.BLUETOOTH_LE,
        deviceType = DeviceType.BIKE_POWER,
        lastSeen = null,
        manufacturer = "Favero",
        deviceName = "Assioma Duo",
        isPaired = true,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = 90,
        deviceTypeIconRes = R.drawable.bt_bike_pwr,
        batteryStatusIconRes = R.drawable.stat_sys_battery_80,
        onEquipmentResId = R.string.devices_on_bikes_text,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = true,
        mainValue = "210 W",
        allValues = null
    )

    @Test
    @Tst("TST-UI-2813.2")
    fun sensorSourceDialogPower_showsQuickCalibrationCardSingleDividerAndDispatchesCallback() {
        var calibratedDeviceId: Long? = null
        val powerDevice = samplePowerDevice(101L)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                SensorSourceDialog(
                    sensorType = SensorType.POWER,
                    sourceDevice = powerDevice,
                    allTelemetry = listOf(
                        DeviceTelemetry(
                            deviceId = 101L,
                            mainValue = SimpleSensorData("210", SensorType.POWER),
                            allValues = listOf(SimpleSensorData("210", SensorType.POWER))
                        )
                    ),
                    allDevices = listOf(powerDevice),
                    onDeviceClick = {},
                    powerMeterControlSnapshot = PowerMeterControlSnapshot(
                        deviceId = 101L,
                        isConnected = true,
                        offsetCompensationSupported = true,
                        operationState = PowerMeterOperationState.CalibrationSuccess(offsetValue = 412, timestampMs = 1L)
                    ),
                    onCalibratePowerMeter = { calibratedDeviceId = it },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("sensor_source_power_calibration_card").assertIsDisplayed()
        composeRule.onNodeWithText("Calibrated (Offset: 412)").assertIsDisplayed()
        // Exactly 1 divider between quick-calibration card and Source Device (REQ-UI-2781)
        composeRule.onAllNodesWithTag("sensor_source_dialog_divider").assertCountEquals(1)

        composeRule.onNodeWithTag("sensor_source_power_calibrate_button").performClick()
        assertEquals(101L, calibratedDeviceId)
    }

    @Test
    @Tst("TST-UI-2813.2")
    fun sensorSourceDialogNonPowerOrDisconnected_omitsQuickCalibrationCard() {
        val powerDevice = samplePowerDevice(102L)
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SensorSourceDialog(
                    sensorType = SensorType.HR,
                    sourceDevice = powerDevice,
                    allTelemetry = emptyList(),
                    allDevices = listOf(powerDevice),
                    onDeviceClick = {},
                    onCalibratePowerMeter = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithTag("sensor_source_power_calibration_card").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2813.2")
    fun quickCalibrationCard_transientDisconnectDisablesCalibrateButton() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                PowerMeterQuickCalibrationCard(
                    snapshot = PowerMeterControlSnapshot(
                        deviceId = 101L,
                        isConnected = false,
                        offsetCompensationSupported = false
                    ),
                    onCalibrateClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("sensor_source_power_calibrate_button").assertIsNotEnabled()
    }

    @Test
    @Tst("TST-UI-2813.2")
    fun trackingSensorStatusBar_zeroHeaderRecompositionsWhenClosedDuringPowerControlUpdates() {
        val activeSensors = MutableStateFlow(setOf(SensorType.POWER))
        val sourceMapping = MutableStateFlow(mapOf(SensorType.POWER to 101L))
        val allTelemetry = MutableStateFlow<List<DeviceTelemetry>>(emptyList())
        val allDevices = MutableStateFlow(listOf(samplePowerDevice(101L)))
        val currentAltitude = MutableStateFlow<Double?>(450.0)
        val matchedLocation = MutableStateFlow<LocationCalibrationStatus?>(null)
        val powerControlFlow = MutableStateFlow(
            PowerMeterControlSnapshot(deviceId = 101L, isConnected = true, offsetCompensationSupported = true)
        )
        var headerRecompositions = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                TrackingSensorStatusBar(
                    activeSensorsFlow = activeSensors,
                    sourceMappingFlow = sourceMapping,
                    allTelemetryFlow = allTelemetry,
                    allDevicesFlow = allDevices,
                    currentAltitudeFlow = currentAltitude,
                    matchedLocationFlow = matchedLocation,
                    onDeviceClick = {},
                    onCalibrateAltitude = { _, _, _ -> },
                    onMenuClick = {},
                    onBarRecomposed = { headerRecompositions++ },
                    observePowerMeterControl = { powerControlFlow },
                    onCalibratePowerMeter = {}
                )
            }
        }

        composeRule.waitForIdle()
        val baseline = headerRecompositions
        repeat(5) { tick ->
            powerControlFlow.value = PowerMeterControlSnapshot(
                deviceId = 101L,
                isConnected = true,
                offsetCompensationSupported = true,
                lastCalibrationOffset = 500 + tick
            )
            composeRule.waitForIdle()
        }
        assertEquals(
            "TrackingSensorStatusBar must incur 0 header recompositions when closed (REQ-UI-2800.12)",
            baseline,
            headerRecompositions
        )
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    @Tst("TST-UI-2813.3")
    fun quickCalibrationCard_darkGerman_capturesRule85Png() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp)
                        .testTag("att6077_quick_cal_dark_de")
                ) {
                    PowerMeterQuickCalibrationCard(
                        snapshot = PowerMeterControlSnapshot(
                            deviceId = 101L,
                            isConnected = true,
                            offsetCompensationSupported = true,
                            operationState = PowerMeterOperationState.CalibrationFailure(
                                PowerMeterCalibrationError.TIMEOUT,
                                1L
                            )
                        ),
                        onCalibrateClick = {}
                    )
                }
            }
        }

        val bmp = composeRule.onNodeWithTag("att6077_quick_cal_dark_de").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "docs/engineering/walkthroughs/img/ATT-6077_de_dark_quick_cal_card.png"
        )
        assertTrue(out.exists() && out.length() > 0L)
    }

    @Test
    @Tst("TST-UI-2813.2")
    fun sensorSourceDialogPower_unsupportedBlePowerMeter_omitsQuickCalibrationCard() {
        val zw73 = samplePowerDevice(103L).copy(
            deviceName = "ZW73-59847",
            manufacturer = "Sensitivus",
            powerFeatures = BikePowerFeatures(pedalPowerBalanceSupported = true, crankRevolutionDataSupported = true)
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SensorSourceDialog(
                    sensorType = SensorType.POWER,
                    sourceDevice = zw73,
                    allTelemetry = listOf(
                        DeviceTelemetry(
                            deviceId = 103L,
                            mainValue = SimpleSensorData("195", SensorType.POWER),
                            allValues = listOf(SimpleSensorData("195", SensorType.POWER))
                        )
                    ),
                    allDevices = listOf(zw73),
                    onDeviceClick = {},
                    powerMeterControlSnapshot = PowerMeterControlSnapshot(
                        deviceId = 103L,
                        isConnected = true,
                        offsetCompensationSupported = false
                    ),
                    onCalibratePowerMeter = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("sensor_source_power_calibration_card").assertDoesNotExist()
        composeRule.onAllNodesWithTag("sensor_source_dialog_divider").assertCountEquals(0)
    }

    @Test
    @Tst("TST-UI-2813.2")
    fun sensorSourceDialogPower_unsupportedBlePowerMeterWithNullSnapshot_omitsQuickCalibrationCard() {
        val zw73 = samplePowerDevice(105L).copy(
            deviceName = "ZW73-59847",
            manufacturer = "Sensitivus",
            powerFeatures = BikePowerFeatures(pedalPowerBalanceSupported = true, crankRevolutionDataSupported = true)
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SensorSourceDialog(
                    sensorType = SensorType.POWER,
                    sourceDevice = zw73,
                    allTelemetry = listOf(
                        DeviceTelemetry(
                            deviceId = 105L,
                            mainValue = SimpleSensorData("195", SensorType.POWER),
                            allValues = listOf(SimpleSensorData("195", SensorType.POWER))
                        )
                    ),
                    allDevices = listOf(zw73),
                    onDeviceClick = {},
                    powerMeterControlSnapshot = null,
                    onCalibratePowerMeter = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("sensor_source_power_calibration_card").assertDoesNotExist()
        composeRule.onAllNodesWithTag("sensor_source_dialog_divider").assertCountEquals(0)
    }

    @Test
    @Tst("TST-UI-2813.2")
    fun sensorSourceDialogPower_antPlusPowerMeter_showsQuickCalibrationCardAndDispatches() {
        var calibratedId: Long? = null
        val antMeter = samplePowerDevice(104L).copy(
            protocol = Protocol.ANT_PLUS,
            deviceName = "ANT+ Power",
            powerFeatures = null
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                SensorSourceDialog(
                    sensorType = SensorType.POWER,
                    sourceDevice = antMeter,
                    allTelemetry = listOf(
                        DeviceTelemetry(
                            deviceId = 104L,
                            mainValue = SimpleSensorData("230", SensorType.POWER),
                            allValues = listOf(SimpleSensorData("230", SensorType.POWER))
                        )
                    ),
                    allDevices = listOf(antMeter),
                    onDeviceClick = {},
                    powerMeterControlSnapshot = PowerMeterControlSnapshot(
                        deviceId = 104L,
                        isConnected = true,
                        offsetCompensationSupported = true
                    ),
                    onCalibratePowerMeter = { calibratedId = it },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("sensor_source_power_calibration_card").assertIsDisplayed()
        composeRule.onNodeWithTag("sensor_source_power_calibrate_button").performClick()
        assertEquals(104L, calibratedId)
    }
}
