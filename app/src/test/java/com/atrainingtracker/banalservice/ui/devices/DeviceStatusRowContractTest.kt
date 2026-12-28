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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.helpers.BatteryStatusHelper
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicedata.getBatteryStatusIconRes
import com.atrainingtracker.testing.GoldenScreenshotOutput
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
 * Behavioral Compose UI contract tests verifying [DeviceStatusRow] connection parameterization
 * and backward compatibility (REQ-UI-268, TST-UI-227.1, TST-UI-227.2, TST-UI-227.3, ATT-2194).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

    @Test
    @Tst("TST-CON-086.5")
    fun batteryIconAndNameHelpers_enforceStrict0To100DomainAndGenuine0PercentCritical_tstCon086_5() {
        val expectedIcons = mapOf(
            -5 to R.drawable.stat_sys_battery_unknown,
            -1 to R.drawable.stat_sys_battery_unknown,
            0 to R.drawable.stat_sys_battery_10,
            1 to R.drawable.stat_sys_battery_10,
            19 to R.drawable.stat_sys_battery_10,
            20 to R.drawable.stat_sys_battery_20,
            39 to R.drawable.stat_sys_battery_20,
            40 to R.drawable.stat_sys_battery_40,
            59 to R.drawable.stat_sys_battery_40,
            60 to R.drawable.stat_sys_battery_60,
            79 to R.drawable.stat_sys_battery_60,
            80 to R.drawable.stat_sys_battery_80,
            100 to R.drawable.stat_sys_battery_80,
            101 to R.drawable.stat_sys_battery_unknown,
            255 to R.drawable.stat_sys_battery_unknown
        )
        for ((pct, expectedIcon) in expectedIcons) {
            assertEquals("getBatteryStatusIconRes($pct)", expectedIcon, getBatteryStatusIconRes(pct))
            @Suppress("DEPRECATION")
            assertEquals("BatteryStatusHelper.getBatteryStatusImageId($pct)", expectedIcon, BatteryStatusHelper.getBatteryStatusImageId(pct))
        }
        assertEquals(R.string.battery_level_unknown, BatteryStatusHelper.getBatteryStatusNameId(-1))
        assertEquals(R.string.battery_level_critical, BatteryStatusHelper.getBatteryStatusNameId(0))
        assertEquals(R.string.battery_level_critical, BatteryStatusHelper.getBatteryStatusNameId(19))
        assertEquals(R.string.battery_level_low, BatteryStatusHelper.getBatteryStatusNameId(20))
        assertEquals(R.string.battery_level_ok, BatteryStatusHelper.getBatteryStatusNameId(40))
        assertEquals(R.string.battery_level_good, BatteryStatusHelper.getBatteryStatusNameId(60))
        assertEquals(R.string.battery_level_new, BatteryStatusHelper.getBatteryStatusNameId(100))
        assertEquals(R.string.battery_level_unknown, BatteryStatusHelper.getBatteryStatusNameId(101))
        assertEquals(R.string.battery_level_unknown, BatteryStatusHelper.getBatteryStatusNameId(255))
    }

    @Test
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
    @Tst("TST-CON-086.5")
    fun deviceStatusRow_enLight_rendersUnknownGenuineZeroAndNormalConsistently_tstCon086_5() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val unknownDev = createDeviceUiData(batteryPercentage = -1, isConnected = false, lastSeen = "Today")
        val bogus255Dev = createDeviceUiData(batteryPercentage = 255, isConnected = false, lastSeen = "Today")
        val realZeroDev = createDeviceUiData(batteryPercentage = 0, isConnected = false, lastSeen = "Today")
        val healthyDev = createDeviceUiData(batteryPercentage = 86, isConnected = true, lastSeen = null)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp)
                        .testTag("att10991_en_light_panel"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("ZW73-59847 — Unknown (-1)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    DeviceStatusRow(device = unknownDev)
                    Text("Invalid Out-of-Range (255 -> Unknown)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    DeviceStatusRow(device = bogus255Dev)
                    Text("Genuine Critical 0% (Red Battery Icon)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    DeviceStatusRow(device = realZeroDev)
                    Text("Polar Sense — Normal 86%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    DeviceStatusRow(device = healthyDev)
                }
            }
        }

        val unknown = context.getString(R.string.devices_unknown)
        val available = context.getString(R.string.devices_available)
        composeTestRule.onAllNodesWithText("$unknown (Today)").assertCountEquals(2)
        composeTestRule.onNodeWithText("0% (Today)").assertIsDisplayed()
        composeTestRule.onNodeWithText("86% ($available)").assertIsDisplayed()
        composeTestRule.onNodeWithText("255% (Today)").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag("att10991_en_light_panel").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(bmp, "docs/engineering/walkthroughs/img/ATT-10991_en_light_battery_status.png")
        assertTrue(out.exists() && out.length() > 0L)
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xhdpi")
    @Tst("TST-CON-086.5")
    fun deviceStatusRow_deDark_rendersUnknownGenuineZeroAndNormalConsistently_tstCon086_5() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val unknownDev = createDeviceUiData(batteryPercentage = -1, isConnected = false, lastSeen = "Heute")
        val realZeroDev = createDeviceUiData(batteryPercentage = 0, isConnected = false, lastSeen = "Heute")
        val healthyDev = createDeviceUiData(batteryPercentage = 86, isConnected = true, lastSeen = null)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp)
                        .testTag("att10991_de_dark_panel"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("ZW73-59847 — Unbekannt (-1)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    DeviceStatusRow(device = unknownDev)
                    Text("Echter 0%-Akku (Rotes Akku-Symbol)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    DeviceStatusRow(device = realZeroDev)
                    Text("Polar Sense — Normal 86%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    DeviceStatusRow(device = healthyDev)
                }
            }
        }

        val unknown = context.getString(R.string.devices_unknown)
        val available = context.getString(R.string.devices_available)
        composeTestRule.onNodeWithText("$unknown (Heute)").assertIsDisplayed()
        composeTestRule.onNodeWithText("0% (Heute)").assertIsDisplayed()
        composeTestRule.onNodeWithText("86% ($available)").assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("att10991_de_dark_panel").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(bmp, "docs/engineering/walkthroughs/img/ATT-10991_de_dark_battery_status.png")
        assertTrue(out.exists() && out.length() > 0L)
    }
}
