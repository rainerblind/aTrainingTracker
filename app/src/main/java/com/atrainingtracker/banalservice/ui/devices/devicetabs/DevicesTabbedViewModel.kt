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

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import com.atrainingtracker.util.safeEnumValueOfOrNull
import com.atrainingtracker.util.safeUnregisterReceiver
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicelist.BatteryFilter
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceFilterCriteria
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceSortOrder
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sealed class to represent the UI state in a clean and type-safe way.
 */
sealed class UiState {
    object AwaitingDeviceTypeSelection : UiState()
    data class DisplayingTabs(val deviceType: DeviceType) : UiState()
}

/**
 * Represents a pending prompt asking the athlete to configure training zones
 * after a new physiological sensor was discovered and auto-paired (REQ-UI-374.6).
 */
data class ZoneOnboardingPrompt(
    val deviceType: DeviceType,
    val deviceName: String
)

/**
 * ViewModel for DevicesTabbedScreen.
 * It manages UI state and business logic, surviving configuration changes.
 */
@android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
class DevicesTabbedViewModel @JvmOverloads constructor(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
    private val settingsDataStore: SettingsDataStore = SettingsDataStore.getInstance(application),
    private val deviceDBRepository: DeviceDataRepository = DeviceDataRepository.getInstance(application),
    private val banalServiceRepository: BANALServiceRepository = BANALServiceRepository.getInstance(application),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    private val _newDeviceDiscoveredEvent = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val newDeviceDiscoveredEvent: SharedFlow<String> = _newDeviceDiscoveredEvent.asSharedFlow()

    private val _zonePromptState = MutableStateFlow<ZoneOnboardingPrompt?>(null)
    val zonePromptState: StateFlow<ZoneOnboardingPrompt?> = _zonePromptState.asStateFlow()

    /**
     * Dismisses the active zone onboarding confirmation prompt.
     */
    fun dismissZonePrompt() {
        _zonePromptState.value = null
    }

    private val deviceDiscoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BANALService.NEW_DEVICE_FOUND_INTENT) {
                // Tell the repository to refresh its data from the DB
                deviceDBRepository.handleNewDeviceFound()

                val deviceId = intent.getLongExtra(BANALService.DEVICE_ID, -1L)
                viewModelScope.launch {
                    val snapshot = if (deviceId != -1L) {
                        deviceDBRepository.getDeviceSnapshotById(deviceId)
                    } else null

                    val resolvedName = snapshot?.deviceName
                        ?: if (deviceId != -1L) {
                            withContext(ioDispatcher) {
                                runCatching {
                                    deviceDBRepository.getDeviceName(deviceId)
                                }.getOrNull()
                            } ?: "Sensor"
                        } else "Sensor"
                    _newDeviceDiscoveredEvent.emit(resolvedName)

                    val resolvedType = snapshot?.deviceType
                        ?: if (deviceId != -1L) {
                            withContext(ioDispatcher) {
                                runCatching {
                                    deviceDBRepository.getDeviceType(deviceId)
                                }.getOrNull()
                            }
                        } else null

                    when (resolvedType) {
                        DeviceType.HRM -> {
                            val isConfigured = settingsDataStore.isHrZonesConfigured.first()
                            if (!isConfigured) {
                                _zonePromptState.value = ZoneOnboardingPrompt(DeviceType.HRM, resolvedName)
                            }
                        }
                        DeviceType.BIKE_POWER -> {
                            val isConfigured = settingsDataStore.isPwrZonesConfigured.first()
                            if (!isConfigured) {
                                _zonePromptState.value = ZoneOnboardingPrompt(DeviceType.BIKE_POWER, resolvedName)
                            }
                        }
                        else -> {
                            // Non-physiological sensors remain silent (REQ-UI-374.6)
                        }
                    }
                }
            }
        }
    }
    val searchingFor: StateFlow<String?> = banalServiceRepository.searchingForDevice
    val isSearchingForNewDevices: StateFlow<Boolean> = banalServiceRepository.isSearchingForNewDevices

    // Active targeted scanning parameters for pairing discovery (REQ-UI-291, ATT-2626)
    private val _scanningProtocol = MutableStateFlow<Protocol?>(null)
    val scanningProtocol: StateFlow<Protocol?> = _scanningProtocol.asStateFlow()

    private val _scanningDeviceType = MutableStateFlow<DeviceType?>(null)
    val scanningDeviceType: StateFlow<DeviceType?> = _scanningDeviceType.asStateFlow()

    private val _filterCriteria = MutableStateFlow(
        savedStateHandle.get<String>(KEY_FILTER_CRITERIA_JSON)?.let {
            DeviceFilterCriteria.fromJson(it)
        } ?: if (savedStateHandle.get<Boolean>(EXTRA_FILTER_CRITICAL_BATTERY) == true) {
            DeviceFilterCriteria(batteryFilter = BatteryFilter.CRITICAL_ONLY)
        } else {
            DeviceFilterCriteria()
        }
    )
    val filterCriteria: StateFlow<DeviceFilterCriteria> = _filterCriteria.asStateFlow()

    fun updateFilterCriteria(criteria: DeviceFilterCriteria) {
        _filterCriteria.value = criteria
        if (criteria.isEmpty) {
            savedStateHandle.remove<String>(KEY_FILTER_CRITERIA_JSON)
        } else {
            savedStateHandle[KEY_FILTER_CRITERIA_JSON] = criteria.toJson()
        }
    }

    fun clearFilterCriteria() {
        updateFilterCriteria(DeviceFilterCriteria())
    }

    fun setCriticalBatteryFilter() {
        updateFilterCriteria(DeviceFilterCriteria(batteryFilter = BatteryFilter.CRITICAL_ONLY))
    }

    private val initialSavedSortOrder: DeviceSortOrder? =
        savedStateHandle.get<String>(KEY_SORT_ORDER)?.let {
            safeEnumValueOfOrNull<DeviceSortOrder>(it)
        }

    @Volatile
    private var hasExplicitSortOrderSelection: Boolean = initialSavedSortOrder != null

    private val _sortOrder = MutableStateFlow(initialSavedSortOrder ?: DeviceSortOrder.ALPHABETICAL)
    val sortOrder: StateFlow<DeviceSortOrder> = _sortOrder.asStateFlow()

    fun setSortOrder(order: DeviceSortOrder) {
        hasExplicitSortOrderSelection = true
        _sortOrder.value = order
        savedStateHandle[KEY_SORT_ORDER] = order.name
        viewModelScope.launch {
            settingsDataStore.setDeviceSortOrder(order)
        }
    }

    private val _uiState = MutableLiveData<UiState>()
    val uiState: LiveData<UiState> = _uiState

    // Protocol is retrieved once from SavedStateHandle with defensive fallback (REQ-STB-011)
    var protocol: Protocol = savedStateHandle.get<String>(BANALService.PROTOCOL)?.let { raw ->
        safeEnumValueOfOrNull<Protocol>(raw)
    } ?: Protocol.ALL.also { savedStateHandle[BANALService.PROTOCOL] = it.name }
        private set

    private var isSearching = false

    init {
        // Register the deviceDiscoveryReceiver
        val filter = IntentFilter(BANALService.NEW_DEVICE_FOUND_INTENT)

        // In Android 14+, we must specify RECEIVER_NOT_EXPORTED or EXPORTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            application.registerReceiver(deviceDiscoveryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            application.registerReceiver(deviceDiscoveryReceiver, filter)
        }

        // Check if deviceType was already saved or provide safe fallback to ALL (REQ-STB-011, REQ-FIL-065.1)
        val savedDeviceType: DeviceType = savedStateHandle.get<String>(BANALService.DEVICE_TYPE)?.let { raw ->
            DeviceType.fromPersistedNameOrNull(raw)
        } ?: DeviceType.ALL.also { savedStateHandle[BANALService.DEVICE_TYPE] = it.name }

        _uiState.value = UiState.DisplayingTabs(savedDeviceType)

        banalServiceRepository.bindToBANALService()

        if (!hasExplicitSortOrderSelection) {
            viewModelScope.launch {
                val persistedOrder = runCatching {
                    settingsDataStore.deviceSortOrderFlow.firstOrNull()
                }.getOrNull()
                if (!hasExplicitSortOrderSelection && persistedOrder != null) {
                    _sortOrder.value = persistedOrder
                    savedStateHandle[KEY_SORT_ORDER] = persistedOrder.name
                }
            }
        }
    }

    /**
     * Dynamically reconfigures protocol and device type filters for pairing sessions (REQ-STB-011).
     */
    fun updateFilters(newProtocol: Protocol, newDeviceType: DeviceType?) {
        protocol = newProtocol
        savedStateHandle[BANALService.PROTOCOL] = newProtocol.name
        val targetType = newDeviceType ?: DeviceType.ALL
        savedStateHandle[BANALService.DEVICE_TYPE] = targetType.name
        _uiState.value = UiState.DisplayingTabs(targetType)
        if (isSearching) {
            banalServiceRepository.stopSearchingForNewDevices()
            banalServiceRepository.startSearchingForNewDevices(protocol, targetType)
        }
    }

    /**
     * Called when the user selects a device type from the dialog.
     * Updates the state and saves it to the SavedStateHandle for process death resilience.
     */
    fun onDeviceTypeSelected(deviceType: DeviceType) {
        if (_uiState.value is UiState.AwaitingDeviceTypeSelection) {
            savedStateHandle[BANALService.DEVICE_TYPE] = deviceType.name
            _uiState.value = UiState.DisplayingTabs(deviceType)
        }
    }

    /**
     * Initiates targeted wireless discovery for a new sensor while keeping all device types
     * visible across the Sensors view tabs without restrictive filtering (REQ-UI-291, ATT-2626).
     */
    fun startPairingScan(protocolToPair: Protocol, deviceTypeToPair: DeviceType) {
        _scanningProtocol.value = protocolToPair
        _scanningDeviceType.value = deviceTypeToPair
        if (isSearching) {
            banalServiceRepository.stopSearchingForNewDevices()
        }
        banalServiceRepository.startSearchingForNewDevices(protocolToPair, deviceTypeToPair)
        isSearching = true
    }

    /**
     * Sends a broadcast to start searching for devices.
     */
    fun startSearching() {
        val currentState = _uiState.value
        if (isSearching || currentState !is UiState.DisplayingTabs) return

        val targetProto = _scanningProtocol.value ?: protocol
        val targetType = _scanningDeviceType.value ?: currentState.deviceType
        banalServiceRepository.startSearchingForNewDevices(targetProto, targetType)

        isSearching = true
    }

    /**
     * Sends a broadcast to stop searching for devices.
     */
    fun stopSearching() {
        if (!isSearching) return

        _scanningProtocol.value = null
        _scanningDeviceType.value = null
        banalServiceRepository.stopSearchingForNewDevices()

        isSearching = false
    }

    override fun onCleared() {
        super.onCleared()
        banalServiceRepository.unbindFromBANALService()
        getApplication<Application>().safeUnregisterReceiver(deviceDiscoveryReceiver, "DevicesTabbedViewModel")
    }

    companion object {
        const val KEY_FILTER_CRITERIA_JSON = "KEY_FILTER_CRITERIA_JSON"
        const val EXTRA_FILTER_CRITICAL_BATTERY = "EXTRA_FILTER_CRITICAL_BATTERY"
        const val KEY_SORT_ORDER = "KEY_SORT_ORDER"
    }
}
