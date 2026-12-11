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

package com.atrainingtracker.banalservice.ui.devices

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI contract tests verifying [DeviceStatusRow] connection parameterization
 * and backward compatibility (REQ-UI-268, TST-UI-227.1, TST-UI-227.2, TST-UI-227.3, ATT-2194).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceStatusRowContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createDeviceUiData(
        batteryPercentage: Int = 85,
        isConnected: Boolean = true,
        lastSeen: String? = null
    ): DeviceUiData = DeviceUiData(
        id = 1L,
        protocol = Protocol.BLUETOOTH_LE,
        deviceType = DeviceType.HRM,
        lastSeen = lastSeen,
        manufacturer = "Polar",
        deviceName = "Polar H10",
        isPaired = true,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = batteryPercentage,
        deviceTypeIconRes = R.drawable.stat_sys_battery_80,
        batteryStatusIconRes = R.drawable.stat_sys_battery_80,
        onEquipmentResId = 0,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = isConnected,
        mainValue = null,
        allValues = null
    )

    @Test
    fun testDeviceStatusRow_rendersConnectedStateWhenIsConnectedTrue() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val device = createDeviceUiData(batteryPercentage = 85, isConnected = false, lastSeen = null)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DeviceStatusRow(device = device, isConnected = true)
            }
        }

        val expected = "85% (${context.getString(R.string.devices_available)})"
        composeTestRule.onNodeWithText(expected).assertIsDisplayed()
    }

    @Test
    fun testDeviceStatusRow_rendersDisconnectedStateWhenIsConnectedFalseAndNoLastSeen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val device = createDeviceUiData(batteryPercentage = 85, isConnected = true, lastSeen = null)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DeviceStatusRow(device = device, isConnected = false)
            }
        }

        val expected = "85% (${context.getString(R.string.devices_not_connected)})"
        composeTestRule.onNodeWithText(expected).assertIsDisplayed()
    }

    @Test
    fun testDeviceStatusRow_defaultsIsConnectedFromDeviceAndHandlesUnknownBattery() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val device = createDeviceUiData(batteryPercentage = -1, isConnected = true, lastSeen = null)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DeviceStatusRow(device = device)
            }
        }

        val unknown = context.getString(R.string.devices_unknown)
        val available = context.getString(R.string.devices_available)
        composeTestRule.onNodeWithText("$unknown ($available)").assertIsDisplayed()
    }
}
