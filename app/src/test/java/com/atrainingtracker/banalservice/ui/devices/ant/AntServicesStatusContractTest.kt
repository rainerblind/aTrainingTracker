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

package com.atrainingtracker.banalservice.ui.devices.ant

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.ui.devices.PairingProtocolBottomSheet
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and contract tests verifying contextual ANT+ status guidance
 * components and UI integration (REQ-UI-296, TST-UI-256, ATT-2513).
 */
// Linked test specs: TST-UI-269
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AntServicesStatusContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testAntServicesStatusCard_rendersCopyAndInvokesCheckAction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var checkClicked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AntServicesStatusCard(onCheckStatusClick = { checkClicked = true })
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.ant_status_card_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_status_card_desc)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_status_card_action))
            .assertIsDisplayed()
            .performClick()
        assertTrue("Clicking ANT+ status action must invoke callback", checkClicked)
    }

    @Test
    fun testAntServicesStatusSheet_rendersServicesStatusAndDismissesOnOk() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        mockkStatic(BANALService::class)
        every { BANALService.isANTPluginServiceInstalled(any()) } returns true
        every { BANALService.isANTRadioServiceInstalled() } returns false
        every { BANALService.hasUsbHostFeature(any()) } returns true
        every { BANALService.isANTUSBServiceInstalled() } returns false

        var dismissed = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AntServicesStatusSheet(onDismiss = { dismissed = true })
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.ant_status_sheet_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_status_usb_dongle_note)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ANT_Installation)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_service_plugin_name)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_service_radio_name)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ant_service_usb_name)).assertIsDisplayed()

        // REQ-UI-309 / ATT-2749: Untinted official ANT+ logo and elimination of BLE hint
        val defaultStrings = LocalizationTestCache.getStrings("values")
        assertFalse(
            "Must not reference ant_status_ble_alternative_note (REQ-UI-309)",
            defaultStrings.containsKey("ant_status_ble_alternative_note")
        )

        composeTestRule.onNodeWithText(context.getString(R.string.OK))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue("Clicking OK must dismiss AntServicesStatusSheet", dismissed)
    }

    @Test
    fun testPairingProtocolBottomSheet_gatesAntPlusOnServiceInstallationAndSelectsBle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        mockkStatic(BANALService::class)
        var allAntInstalled = false
        every { BANALService.areAllANTServicesInstalled(any()) } answers { allAntInstalled }

        var selectedProtocol: Protocol? = null
        var antMissingTriggered = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                PairingProtocolBottomSheet(
                    onProtocolSelected = { selectedProtocol = it },
                    onDismiss = {},
                    onAntServicesMissing = { antMissingTriggered = true }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.devices_pair_protocol_ant))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue("Clicking ANT+ when services are missing must invoke onAntServicesMissing", antMissingTriggered)
        assertEquals(null, selectedProtocol)

        allAntInstalled = true
        composeTestRule.onNodeWithText(context.getString(R.string.devices_pair_protocol_ant))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(Protocol.ANT_PLUS, selectedProtocol)

        composeTestRule.onNodeWithText(context.getString(R.string.devices_pair_protocol_ble))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(Protocol.BLUETOOTH_LE, selectedProtocol)
    }
}
