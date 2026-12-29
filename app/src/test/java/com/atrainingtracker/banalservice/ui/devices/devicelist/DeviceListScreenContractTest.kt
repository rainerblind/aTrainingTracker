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

package com.atrainingtracker.banalservice.ui.devices.devicelist

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI contract tests for [DeviceListScreen] empty-state search action and scan guard
 * (REQ-SEN-020, TST-SEN-020.4, ATT-4051).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceListScreenContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testDeviceListScreen_emptyStateDisplaysSearchHintAndDispatchesScanCallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockViewModel = mockk<DeviceListViewModel>(relaxed = true)
        every { mockViewModel.getFilteredDevices(any(), any(), any()) } returns flowOf(emptyList())

        var scanClicked = false
        val spec = DeviceFilterSpec(
            protocol = Protocol.BLUETOOTH_LE,
            deviceType = DeviceType.ALL,
            filterType = DeviceFilterType.PAIRED
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DeviceListScreen(
                    viewModel = mockViewModel,
                    filterSpec = spec,
                    isSearchingForNewDevices = false,
                    onDeviceSelected = {},
                    onDeleteDevice = {},
                    onScanForSensors = { scanClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.devices_no_paired_devices)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_empty_state_search_hint)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_action_search_sensors))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue("Clicking empty-state search button must invoke onScanForSensors", scanClicked)
    }

    @Test
    fun testDeviceListScreen_hidesEmptyStateSearchActionWhileActivelyScanning() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockViewModel = mockk<DeviceListViewModel>(relaxed = true)
        every { mockViewModel.getFilteredDevices(any(), any(), any()) } returns flowOf(emptyList())

        val spec = DeviceFilterSpec(
            protocol = Protocol.BLUETOOTH_LE,
            deviceType = DeviceType.ALL,
            filterType = DeviceFilterType.CONNECTED
        )

        composeTestRule.mainClock.autoAdvance = false
        try {
            composeTestRule.setContent {
                ATrainingTrackerTheme {
                    DeviceListScreen(
                        viewModel = mockViewModel,
                        filterSpec = spec,
                        isSearchingForNewDevices = true,
                        onDeviceSelected = {},
                        onDeleteDevice = {},
                        onScanForSensors = {}
                    )
                }
            }
            composeTestRule.mainClock.advanceTimeBy(100L)

            composeTestRule.onNodeWithText(
                context.getString(R.string.devices_no_devices_available)
            ).assertIsDisplayed()
            composeTestRule.onNodeWithText(
                context.getString(R.string.devices_empty_state_search_hint)
            ).assertDoesNotExist()
            composeTestRule.onNodeWithText(
                context.getString(R.string.devices_action_search_sensors)
            ).assertDoesNotExist()
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
    }
}
