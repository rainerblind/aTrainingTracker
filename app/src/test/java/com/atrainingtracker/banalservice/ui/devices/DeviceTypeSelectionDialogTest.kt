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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.helpers.UIHelper
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and domain tests for DeviceTypeSelectionDialog (REQ-UI-290, TST-UI-250, ATT-2625).
 * Verifies that the dialog defaults to omitting the "All" button (showAllOption = false)
 * during sensor pairing flows while preserving targeted device profile resolution and optional All selection.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceTypeSelectionDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testDeviceTypeSelectionDialog_omitsAllOptionByDefaultAndSelectsRemoteType() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var selectedType: DeviceType? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DeviceTypeSelectionDialog(
                    protocol = Protocol.BLUETOOTH_LE,
                    onSelected = { selectedType = it },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.select_device_type)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_all)).assertDoesNotExist()

        val hrmLabel = context.getString(UIHelper.getNameId(DeviceType.HRM))
        composeTestRule.onNodeWithText(hrmLabel)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(DeviceType.HRM, selectedType)
    }

    @Test
    fun testDeviceTypeSelectionDialog_showsAllOptionWhenEnabledAndInvokesCallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var selectedType: DeviceType? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DeviceTypeSelectionDialog(
                    protocol = Protocol.ANT_PLUS,
                    onSelected = { selectedType = it },
                    onDismiss = {},
                    showAllOption = true
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.devices_all))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(DeviceType.ALL, selectedType)
    }

    @Test
    fun testDeviceTypeResolution_antPlusRemoteTypesAreNonEmpty() {
        val antPlusTypes = DeviceType.getRemoteDeviceTypes(Protocol.ANT_PLUS)
        assertTrue("ANT+ remote device types must not be empty", antPlusTypes.isNotEmpty())
        assertTrue("ANT+ remote device types must contain HRM", antPlusTypes.contains(DeviceType.HRM))
        assertFalse("ANT+ remote device types must NOT contain DeviceType.ALL in remote listing", antPlusTypes.contains(DeviceType.ALL))
    }

    @Test
    fun testDeviceTypeResolution_bleRemoteTypesAreNonEmpty() {
        val bleTypes = DeviceType.getRemoteDeviceTypes(Protocol.BLUETOOTH_LE)
        assertTrue("BLE remote device types must not be empty", bleTypes.isNotEmpty())
        assertTrue("BLE remote device types must contain HRM", bleTypes.contains(DeviceType.HRM))
        assertFalse("BLE remote device types must NOT contain DeviceType.ALL in remote listing", bleTypes.contains(DeviceType.ALL))
    }
}
