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

package com.atrainingtracker.banalservice.ui.devices.devicetabs

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceFilterCriteria
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceListViewModel
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceSortOrder
import com.atrainingtracker.banalservice.ui.devices.devicelist.ZoneOnboardingEvent
import com.atrainingtracker.trainingtracker.ui.equipment.EquipmentViewModel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI contract test for DevicesTabbedScreen 5-tab structure and sort order
 * menu (REQ-UI-284, TST-UI-244.1, ATT-2465).
 */
// Linked test specs: TST-UI-251
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevicesTabbedScreenContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createMockTabViewModel(): DevicesTabbedViewModel {
        val tabVm = mockk<DevicesTabbedViewModel>(relaxed = true)
        every { tabVm.uiState } returns MutableLiveData(UiState.DisplayingTabs(DeviceType.ALL))
        every { tabVm.protocol } returns Protocol.ALL
        every { tabVm.isSearchingForNewDevices } returns MutableStateFlow(false)
        every { tabVm.scanningProtocol } returns MutableStateFlow(null)
        every { tabVm.scanningDeviceType } returns MutableStateFlow(null)
        every { tabVm.filterCriteria } returns MutableStateFlow(DeviceFilterCriteria())
        every { tabVm.sortOrder } returns MutableStateFlow(DeviceSortOrder.ALPHABETICAL)
        every { tabVm.zonePromptState } returns MutableStateFlow(null)
        every { tabVm.newDeviceDiscoveredEvent } returns MutableSharedFlow()
        return tabVm
    }

    private fun createMockListViewModel(): DeviceListViewModel {
        val listVm = mockk<DeviceListViewModel>(relaxed = true)
        every { listVm.zoneNavigationEvent } returns MutableSharedFlow<ZoneOnboardingEvent>()
        every { listVm.getFilteredDevices(any(), any(), any()) } returns MutableStateFlow(emptyList())
        every { listVm.swapOrUpgradeDialogEvent } returns MutableStateFlow(null)
        every { listVm.keepExternalSensorDialogEvent } returns MutableStateFlow(null)
        every { listVm.garageNudgeEvent } returns MutableStateFlow(null)
        return listVm
    }

    private fun createMockEquipmentViewModel(): EquipmentViewModel {
        val eqVm = mockk<EquipmentViewModel>(relaxed = true)
        every { eqVm.bikes } returns MutableStateFlow(emptyList())
        every { eqVm.shoes } returns MutableStateFlow(emptyList())
        every { eqVm.bikeSensors } returns MutableStateFlow(emptyList())
        every { eqVm.shoeSensors } returns MutableStateFlow(emptyList())
        return eqVm
    }

    @Test
    fun testDevicesTabbedScreen_rendersFiveTabsAndSortOrderMenu() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tabVm = createMockTabViewModel()
        val listVm = createMockListViewModel()
        val eqVm = createMockEquipmentViewModel()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DevicesTabbedScreen(
                    tabViewModel = tabVm,
                    listViewModel = listVm,
                    equipmentViewModel = eqVm
                )
            }
        }

        // 1. All 5 tabs are rendered (available, paired, known, bikes, shoes)
        composeTestRule.onNodeWithText(context.getString(R.string.devices_tab_available)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_tab_paired)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_tab_known)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_tab_bikes)).assertExists()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_tab_shoes)).assertExists()

        // 2. Sort menu opens and dispatches selected DeviceSortOrder
        composeTestRule.onNodeWithTag("devices_sort_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_sort_alphabetical)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_sort_first_seen)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_sort_last_usage)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.devices_sort_battery_level))
            .assertIsDisplayed()
            .performClick()
        verify { tabVm.setSortOrder(DeviceSortOrder.BATTERY_LEVEL) }
    }

    @Test
    fun testDevicesTabbedScreen_sortOrderEnumHasFourDimensions() {
        assertEquals(4, DeviceSortOrder.entries.size)
    }
}
