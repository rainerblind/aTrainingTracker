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

package com.atrainingtracker.banalservice.ui.devices.devicedata

import android.app.Application
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.map
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseMigrationV20Helper
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper
import com.atrainingtracker.banalservice.devices.DeviceRegistryGateway
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.PairedRemoteDeviceRecord
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleBatteryLevelValidator
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
import com.atrainingtracker.banalservice.tpms.ItpmsCalibrationCarryOverStore
import com.atrainingtracker.banalservice.ui.devices.devicedata.RawDeviceDataProvider
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.CrankLengthPersistencePort
import com.atrainingtracker.trainingtracker.repositories.DeviceBaselineEvents
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pure domain representation of a device with battery percentage and threshold warning (REQ-UI-511.1).
 */
data class CriticalBatteryDevice(
    val name: String,
    val batteryPercentage: Int,
    val deviceId: Long
)

/**
 * Pure domain representation of a paired remote device for service coordination (REQ-TRK-066.3).
 */
data class PairedRemoteDeviceDto(
    val id: Long,
    val isPaired: Boolean,
    val deviceType: DeviceType?,
    val antDeviceNumber: Int,
    val btAddress: String?
)

/**
 * Pure domain representation of basic remote sensor identification (REQ-UI-511.1).
 */
data class SimpleSensorInfo(
    val id: Long,
    val name: String,
    val deviceType: DeviceType? = null
)

/**
 * A repository that acts as a single source of truth for workout data.
 * It abstracts the data source (database) from the ViewModels.
 */

@Suppress("TooManyFunctions")
class DeviceDataRepository @androidx.annotation.VisibleForTesting internal constructor(
    private val application: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    mainDispatcher: CoroutineDispatcher = defaultMainDispatcher
) : DeviceRegistryGateway, CrankLengthPersistencePort {
    companion object {
        private val TAG = DeviceDataRepository::class.java.simpleName
        private val DEBUG = BANALService.getDebug(true)

        private val defaultMainDispatcher: CoroutineDispatcher
            get() = try {
                val main = Dispatchers.Main
                main.isDispatchNeeded(kotlin.coroutines.EmptyCoroutineContext)
                main
            } catch (_: Throwable) {
                Dispatchers.Default
            }

        // The single, volatile instance of the repository.
        // @Volatile guarantees that writes to this field are immediately visible to other threads.
        @Volatile
        private var INSTANCE: DeviceDataRepository? = null

        /**
         * Gets the singleton instance of the DeviceDataRepository.
         *
         * @param application The application context, needed to create the instance for the first time.
         * @return The single instance of DeviceDataRepository.
         */
        fun getInstance(application: Application): DeviceDataRepository {
            return getInstance(application as Context)
        }

        @JvmStatic
        fun getInstance(context: Context): DeviceDataRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val safeContext = try {
                        context.applicationContext ?: context
                    } catch (_: Throwable) {
                        context
                    }
                    DeviceDataRepository(safeContext).also { INSTANCE = it }
                }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: DeviceDataRepository? = null) {
            INSTANCE?.repositoryScope?.cancel()
            INSTANCE = newInstance
        }

        init {
            DevicesDatabaseManager.setBatteryUpdateListener { deviceId, percentage ->
                notifyBatteryUpdated(deviceId, percentage)
            }
            DeviceBaselineEvents.registerBaselineLearnedListener { deviceId, baselineMeters ->
                INSTANCE?._allDevices?.update { list ->
                    list.map { if (it.id == deviceId) it.copy(baselineCircumference = baselineMeters) else it }
                }
            }
            BikePowerSensorsHelper.setPowerBalanceScalePersistedListener { deviceId, mergedFlags ->
                val features = BikePowerFeatures.fromFeatureFlags(mergedFlags)
                INSTANCE?._allDevices?.update { list ->
                    list.map { dev ->
                        if (dev.id == deviceId && dev.deviceType == DeviceType.BIKE_POWER) {
                            dev.copy(powerFeaturesFlags = mergedFlags, powerFeatures = features)
                        } else dev
                    }
                }
            }
            CrankLengthPersistencePort.registerProvider { ctx -> getInstance(ctx) }
        }

        private val _deviceBatteryUpdates = MutableSharedFlow<Pair<Long, Int>>(extraBufferCapacity = 64)
        val deviceBatteryUpdates: SharedFlow<Pair<Long, Int>> = _deviceBatteryUpdates.asSharedFlow()

        @JvmStatic
        fun notifyBatteryUpdated(deviceId: Long, percentage: Int) {
            _deviceBatteryUpdates.tryEmit(Pair(deviceId, percentage))
        }

        /**
         * Reactive event stream emitting the affected device ID whenever `baselineCircumference`
         * is persisted or reset in `Devices.db` (REQ-SEN-034.1).
         */
        @JvmStatic
        val baselineCircumferenceChanged: SharedFlow<Long>
            get() = DeviceBaselineEvents.baselineCircumferenceChanged

        /** Sentinel for explicit iTPMS baseline reset (`REQ-SEN-036.4`, `REQ-PRO-050.3`). */
        const val BASELINE_PENDING_RECALIBRATION: Double = DeviceBaselineEvents.BASELINE_PENDING_RECALIBRATION

        @JvmStatic
        fun notifyBaselineCircumferenceChanged(deviceId: Long) {
            DeviceBaselineEvents.notifyBaselineCircumferenceChanged(deviceId)
        }

        /** Updates existing `INSTANCE?._allDevices` only (no cold-create, `§5.5`) (`REQ-SEN-036.3`). */
        @JvmStatic
        @JvmOverloads
        fun notifyBaselineCircumferenceLearned(
            deviceId: Long,
            baselineMeters: Double,
            emitChanged: Boolean = true
        ) {
            DeviceBaselineEvents.notifyBaselineCircumferenceLearned(deviceId, baselineMeters, emitChanged)
        }

        @JvmStatic
        fun isBikeSensor(deviceType: DeviceType?): Boolean = DevicesDatabaseManager.isBikeSensor(deviceType)

        @JvmStatic
        fun isRunSensor(deviceType: DeviceType?): Boolean = DevicesDatabaseManager.isRunSensor(deviceType)

        @JvmStatic
        fun isSharedSensor(deviceType: DeviceType?): Boolean = DevicesDatabaseManager.isSharedSensor(deviceType)

        /**
         * Returns true if a device with [protocol] and [deviceType] supports equipment linking
         * (bikes/shoes). Built-in smartphone sensors ([Protocol.SMARTPHONE]) and body-worn HR
         * straps ([DeviceType.HRM]) are excluded (`REQ-UI-2808`).
         */
        @JvmStatic
        fun supportsEquipmentLinking(protocol: Protocol?, deviceType: DeviceType?): Boolean =
            protocol != Protocol.SMARTPHONE &&
                deviceType != null &&
                deviceType != DeviceType.HRM &&
                (isBikeSensor(deviceType) || isRunSensor(deviceType) || isSharedSensor(deviceType))
    }

    private val repositoryScope = CoroutineScope(
        mainDispatcher + SupervisorJob() + CoroutineExceptionHandler { _, throwable ->
            runCatching { if (DEBUG) Log.e(TAG, "DeviceDataRepository coroutine error", throwable) }
        }
    )

    @androidx.annotation.VisibleForTesting
    fun cancelScopeForTesting() {
        repositoryScope.cancel()
    }

    @androidx.annotation.VisibleForTesting
    internal fun seedDevicesForTesting(devices: List<DeviceUiData>) {
        _allDevices.value = devices
    }

    // access to the databases
    private val devicesDatabaseManager by lazy { DevicesDatabaseManager.getInstance(application) }
    private val equipmentDbHelper by lazy { EquipmentDbHelper.getInstance(application) }
    private val equipmentRepository by lazy { EquipmentRepository.getInstance(application) }
    private val discoveryManager by lazy { EquipmentAndSportTypeDiscoveryManager.getInstance(application) }
    private val mapper by lazy { RawDeviceDataProvider(devicesDatabaseManager, equipmentDbHelper, discoveryManager) }

    private val _allDevices = MutableStateFlow<List<DeviceUiData>>(emptyList())
    val allDevices: StateFlow<List<DeviceUiData>> = _allDevices.asStateFlow()

    init {
        // Automatically load all devices when the repository is first created
        repositoryScope.launch {
            loadAllDevices()
        }
        // Reactively observe external equipment link modifications and invalidate cache (REQ-UI-257)
        repositoryScope.launch {
            EquipmentRepository.equipmentLinksChanged.collect { affectedDeviceId ->
                if (affectedDeviceId != null) {
                    refreshDeviceFromDb(affectedDeviceId)
                } else {
                    loadAllDevices()
                }
            }
        }
        // Reactively observe battery updates and refresh cache atomically (REQ-CON-007, REQ-CON-085.6, REQ-SET-147.1)
        repositoryScope.launch {
            deviceBatteryUpdates.collect { (deviceId, percentage) ->
                if (!BleBatteryLevelValidator.isValidBatteryPercentage(percentage)) return@collect
                val updatedIconRes = getBatteryStatusIconRes(percentage)
                _allDevices.update { currentList ->
                    currentList.map {
                        if (it.id == deviceId) {
                            it.copy(batteryPercentage = percentage, batteryStatusIconRes = updatedIconRes)
                        } else {
                            it
                        }
                    }
                }
            }
        }
    }

    fun getDeviceById(id: Long): DeviceUiData? {
        return allDevices.value.find { it.id == id }
    }

    /**
     * Gets a single, non-live snapshot of a device by its ID from the currently loaded list.
     * This is useful for getting an initial value without establishing observation.
     * @param id The ID of the device to find.
     * @return The [DeviceUiData] object if found, otherwise null.
     */
    fun getDeviceSnapshotById(id: Long): DeviceUiData? {
        // Access the current value of the LiveData and find the item.
        // It's safe to do this on a background thread.
        return allDevices.value.find { it.id == id }
    }

    override fun getDeviceType(deviceId: Long): DeviceType? {
        return allDevices.value.find { it.id == deviceId }?.deviceType
            ?: devicesDatabaseManager.getDeviceType(deviceId)
    }

    /**
     * Retrieves devices with battery levels at or below [threshold] (REQ-UI-507.5, REQ-UI-511.1).
     */
    fun getCriticalBatteryDevices(threshold: Int): List<CriticalBatteryDevice> {
        return devicesDatabaseManager.getCriticalBatteryDevices(threshold).map {
            CriticalBatteryDevice(it.name, it.batteryPercentage, it.deviceId)
        }
    }

    /**
     * Checks if a device is paired (REQ-UI-507.5).
     */
    override fun isPaired(deviceId: Long): Boolean {
        return devicesDatabaseManager.isPaired(deviceId)
    }

    /**
     * Retrieves the custom or default name for a device (REQ-UI-507.5).
     */
    fun getDeviceName(deviceId: Long): String? {
        return devicesDatabaseManager.getDeviceName(deviceId)
    }

    /**
     * Checks if at least one remote sensor (ANT+ or BLE) is paired (REQ-UI-507.5).
     */
    override fun hasPairedRemoteDevices(): Boolean {
        return devicesDatabaseManager.hasPairedRemoteDevices()
    }

    /**
     * Checks if at least one Bluetooth LE device is paired (REQ-UI-507.5).
     */
    fun hasPairedBluetoothDevices(): Boolean {
        return devicesDatabaseManager.hasPairedBluetoothDevices()
    }

    /**
     * Checks if at least one Heart Rate (HRM) device is paired (ATT-7532 / REQ-UI-525.2).
     */
    fun hasPairedHeartRateDevices(): Boolean {
        return devicesDatabaseManager.hasPairedHeartRateDevices()
    }

    /**
     * Checks if at least one smartphone GPS or Google Fused location device is paired (REQ-PRI-007 / ATT-9638).
     */
    fun hasPairedLocationDevices(): Boolean {
        val gpsId = devicesDatabaseManager.speedAndLocationGPSDeviceId
        if (devicesDatabaseManager.isPaired(gpsId)) return true
        val fusedId = devicesDatabaseManager.speedAndLocationGoogleFusedDeviceId
        return devicesDatabaseManager.isPaired(fusedId)
    }

    /**
     * Retrieves summary information for all remote sensors (REQ-UI-507.5, REQ-UI-511.1).
     */
    val allRemoteSensors: List<SimpleSensorInfo>
        get() = devicesDatabaseManager.allRemoteSensors.map {
            SimpleSensorInfo(it.id, it.name, it.deviceType)
        }

    /**
     * Retrieves summary information for sensors compatible with [sportType] (REQ-UI-507.5, REQ-UI-511.1).
     */
    fun getSensorsForSportType(sportType: BSportType): List<SimpleSensorInfo> {
        return devicesDatabaseManager.getSensorsForSportType(sportType).map {
            SimpleSensorInfo(it.id, it.name, it.deviceType)
        }
    }

    /**
     * Refreshes the data for a single device by its ID. It loads the  raw data
     * from the database, translates it and updates it in the main list.
     */
    suspend fun refreshDeviceFromDb(id: Long) {
        withContext(ioDispatcher) {
            val refreshedRawDeviceData = devicesDatabaseManager.getDeviceCursor(id)?.use { cursor ->
                if (cursor.moveToFirst()) mapper.getDeviceData(cursor) else null
            }

            if (refreshedRawDeviceData != null) {
                val refreshedUiDeviceData = raw2UiDeviceData(refreshedRawDeviceData, application)
                _allDevices.update { currentList ->
                    if (currentList.any { it.id == id }) {
                        currentList.map { if (it.id == id) refreshedUiDeviceData else it }
                    } else {
                        currentList + refreshedUiDeviceData
                    }
                }
            }
        }
    }

    /**
     * Loads or reloads all devices from the database and updates the LiveData.
     */
    suspend fun loadAllDevices() {
        withContext(ioDispatcher) {
            val uiDeviceDataList = mutableListOf<DeviceUiData>()
            val batchSnapshot = mapper.createBatchSnapshot()
            devicesDatabaseManager.getCursorForAllDevices()?.use { c ->
                if (c.moveToFirst()) {
                    do {
                        try {
                            val rawData = mapper.getDeviceData(c, batchSnapshot)
                            uiDeviceDataList.add(raw2UiDeviceData(rawData, application))
                        } catch (e: Exception) {
                            Log.e("DeviceDataRepository", "Error parsing device from DB: ${e.message}")
                        }
                    } while (c.moveToNext())
                }
            }
            uiDeviceDataList.forEach { device ->
                runCatching { backfillLegacyPolarIdentityIfNeeded(device) }
                    .onFailure { e ->
                        Log.w("DeviceDataRepository", "Legacy Polar backfill skipped for device ${device.id}: ${e.message}")
                    }
            }
            _allDevices.value = uiDeviceDataList
        }
    }

    /**
     * Backfills a hardware-overridable legacy Polar sensor classification (`H10` / `VERITY_SENSE`)
     * and canonical 8-hex ID for pre-`ATT-8717` paired BLE HRM rows lacking hardware DIS/GATT metadata
     * (`REQ-CON-049.3`). Also preserves legacy `offline_rec_`-only Verity Sense devices (whose display
     * name no longer carries Verity tokens) so renaming them to `"Polar H10"` cannot bleed into H10.
     */
    fun backfillLegacyPolarIdentityIfNeeded(device: DeviceUiData) {
        if (device.protocol != Protocol.BLUETOOTH_LE || device.deviceType != DeviceType.HRM) return
        val mac = devicesDatabaseManager.getBluetoothMACAddress(device.id)?.takeIf { it.isNotBlank() } ?: return
        if (PolarOfflineCapabilityStore.isConfirmedNonPolarGatt(application, mac) ||
            PolarOfflineCapabilityStore.hasHardwareDeviceType(application, mac) ||
            PolarOfflineCapabilityStore.isLegacyNameHeuristicSuppressed(application, mac)
        ) {
            return
        }
        if (device.manufacturer.isNotBlank() && !device.manufacturer.contains("polar", ignoreCase = true)) {
            return
        }
        val legacyType = when {
            PolarOfflineGattCoordinator.isPolarH10Name(device.deviceName, device.manufacturer) ->
                PolarOfflineCapabilityStore.PolarDeviceType.H10
            PolarOfflineGattCoordinator.isPolarVeritySenseName(device.deviceName, device.manufacturer) ->
                PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE
            PolarOfflineCapabilityStore.hasOfflineRecordingCapability(application, mac) ->
                PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE
            else -> PolarOfflineCapabilityStore.PolarDeviceType.UNKNOWN
        }
        if (legacyType != PolarOfflineCapabilityStore.PolarDeviceType.UNKNOWN) {
            val extractedId = PolarOfflineGattCoordinator.extractPolarId(application, device.deviceName, mac)
                .takeIf { PolarOfflineCapabilityStore.isValidCanonicalPolarId(it) }
            PolarOfflineCapabilityStore.seedLegacyDeviceTypeIfUnknown(application, mac, legacyType, extractedId)
        }
    }

    /**
     * Called when a new device has been discovered and added to the database
     * by the BANALService. This refreshes the local LiveData list.
     */
    fun handleNewDeviceFound() {
        repositoryScope.launch {
            if (DEBUG) Log.d(TAG, "New device broadcast received - reloading all devices")
            loadAllDevices()
        }
    }


    /**
     * Updates a device's properties based on the final UI state.
     * This method translates the UI data into actions, like sending broadcasts to the BANALService.
     * This function should be called from a coroutine scope (e.g., viewModelScope).
     *
     * @param finalState The DeviceUiData object containing the desired final state.
     */
    suspend fun updateDevice(
        finalState: DeviceUiData,
        preserveRunSpeedFallbackFactor: Boolean = false
    ) {
        withContext(ioDispatcher) {
            val originalState = getDeviceSnapshotById(finalState.id) ?: return@withContext
            if (originalState == finalState) return@withContext

            handlePolarRenameHeuristic(originalState, finalState)
            val values = createContentValuesForUpdate(originalState, finalState, preserveRunSpeedFallbackFactor)
            if (values.size() > 0) {
                devicesDatabaseManager.updateDeviceFields(finalState.id, values)
            }

            val updatedPowerFlags = persistBlePowerBalanceScaleIfChanged(originalState, finalState)
            val baseStoredState = if (preserveRunSpeedFallbackFactor && finalState.deviceType == DeviceType.RUN_SPEED) {
                finalState.copy(
                    calibrationFactor = originalState.calibrationFactor,
                    crankLengthMm = originalState.crankLengthMm
                )
            } else {
                finalState.copy(crankLengthMm = originalState.crankLengthMm)
            }
            val storedUiState = if (updatedPowerFlags != null) {
                baseStoredState.copy(
                    powerFeaturesFlags = updatedPowerFlags,
                    powerFeatures = BikePowerFeatures.fromFeatureFlags(updatedPowerFlags)
                )
            } else {
                baseStoredState
            }
            _allDevices.update { currentList ->
                currentList.map { if (it.id == finalState.id) storedUiState else it }
            }

            val equipmentLinksModified = persistEquipmentLinksForUpdate(originalState, finalState)
            dispatchDeviceUpdateBroadcasts(
                originalState,
                storedUiState,
                preserveRunSpeedFallbackFactor,
                equipmentLinksModified
            )
        }
    }

    private fun persistBlePowerBalanceScaleIfChanged(
        originalState: DeviceUiData,
        finalState: DeviceUiData
    ): Int? {
        val isBlePower = finalState.protocol == Protocol.BLUETOOTH_LE &&
            finalState.deviceType == DeviceType.BIKE_POWER
        val oldMode = originalState.powerFeatures?.powerBalanceScaleMode
            ?: BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT
        val newMode = finalState.powerFeatures?.powerBalanceScaleMode
            ?: BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT
        return if (isBlePower && oldMode != newMode) {
            synchronized(BikePowerSensorsHelper.BIKE_POWER_SENSOR_FLAGS_LOCK) {
                val freshFlags = devicesDatabaseManager.getBikePowerSensorFlags(finalState.id)
                val mergedFlags = BikePowerSensorsHelper.withPowerBalanceScaleMode(freshFlags, newMode)
                devicesDatabaseManager.putBikePowerSensorFlags(finalState.id, mergedFlags)
                mergedFlags
            }
        } else {
            null
        }
    }

    private fun handlePolarRenameHeuristic(originalState: DeviceUiData, finalState: DeviceUiData) {
        val renamedBleHrm = originalState.protocol == Protocol.BLUETOOTH_LE &&
            originalState.deviceType == DeviceType.HRM &&
            originalState.deviceName != finalState.deviceName
        if (!renamedBleHrm) return
        backfillLegacyPolarIdentityIfNeeded(originalState)
        val mac = devicesDatabaseManager.getBluetoothMACAddress(finalState.id)?.takeIf { it.isNotBlank() }
        val isUnknownPolar = mac != null &&
            PolarOfflineCapabilityStore.getDeviceType(application, mac) ==
            PolarOfflineCapabilityStore.PolarDeviceType.UNKNOWN &&
            !PolarOfflineCapabilityStore.isConfirmedNonPolarGatt(application, mac) &&
            !PolarOfflineCapabilityStore.hasPolarServiceCapability(application, mac) &&
            !PolarOfflineCapabilityStore.hasOfflineRecordingCapability(application, mac)
        if (isUnknownPolar) {
            PolarOfflineCapabilityStore.suppressLegacyNameHeuristicIfUnknown(application, mac!!)
        }
    }

    private fun persistEquipmentLinksForUpdate(originalState: DeviceUiData, finalState: DeviceUiData): Boolean {
        val canLink = supportsEquipmentLinking(finalState.protocol, finalState.deviceType)
        val linksModified = canLink && originalState.linkedEquipment != finalState.linkedEquipment
        val wheelPosModified = canLink && isWheelSpeedSensor(finalState.deviceType) &&
            originalState.linkedWheelPositions != finalState.linkedWheelPositions
        if (!linksModified && !wheelPosModified) return false

        if (isWheelSpeedSensor(finalState.deviceType)) {
            persistWheelSensorLinks(originalState, finalState)
        } else if (linksModified) {
            equipmentDbHelper.setEquipmentLinks(finalState.id.toInt(), finalState.linkedEquipment)
            if (finalState.deviceType == DeviceType.RUN_SPEED) {
                EquipmentRepository.notifyEquipmentLinksChanged(null)
            }
        }
        return linksModified
    }

    private fun persistWheelSensorLinks(originalState: DeviceUiData, finalState: DeviceUiData) {
        for (eqName in originalState.linkedEquipment.filter { it !in finalState.linkedEquipment }) {
            val eqId = equipmentDbHelper.getEquipmentId(eqName)
            if (eqId > 0L) equipmentRepository.setDeviceLink(eqId, finalState.id, false)
        }
        for (eqName in finalState.linkedEquipment) {
            val eqId = equipmentDbHelper.getEquipmentId(eqName)
            if (eqId > 0L) {
                val targetPos = finalState.linkedWheelPositions[eqName] ?: WheelPosition.UNSPECIFIED
                equipmentRepository.setWheelSensorLink(eqId, finalState.id, targetPos, swapConflict = true)
            }
        }
        EquipmentRepository.notifyEquipmentLinksChanged(null)
    }

    private fun dispatchDeviceUpdateBroadcasts(
        originalState: DeviceUiData,
        finalState: DeviceUiData,
        preserveRunSpeedFallbackFactor: Boolean,
        equipmentLinksModified: Boolean
    ) {
        if (originalState.wheelCircumference != finalState.wheelCircumference) {
            sendCalibrationChangedBroadcast(finalState.id, finalState.wheelCircumference?.div(1000.0))
        }
        if (finalState.protocol == Protocol.BLUETOOTH_LE &&
            finalState.deviceType == DeviceType.BIKE_POWER &&
            originalState.powerFeatures?.powerBalanceScaleMode != finalState.powerFeatures?.powerBalanceScaleMode
        ) {
            sendPowerBalanceScaleChangedBroadcast(
                finalState.id,
                finalState.powerFeatures?.powerBalanceScaleMode
                    ?: BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT
            )
        }
        dispatchRunSpeedSyncIfNeeded(originalState, finalState, preserveRunSpeedFallbackFactor, equipmentLinksModified)
        handleItpmsAndPairingBroadcasts(originalState, finalState)
    }

    private fun dispatchRunSpeedSyncIfNeeded(
        originalState: DeviceUiData,
        finalState: DeviceUiData,
        preserveRunSpeedFallbackFactor: Boolean,
        equipmentLinksModified: Boolean
    ) {
        if (finalState.deviceType != DeviceType.RUN_SPEED) return
        if (!preserveRunSpeedFallbackFactor && originalState.calibrationFactor != finalState.calibrationFactor) {
            sendCalibrationChangedBroadcast(finalState.id, finalState.calibrationFactor)
        }
        if (equipmentLinksModified || originalState.footPodAutoCalibrate != finalState.footPodAutoCalibrate) {
            runCatching {
                com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
                    .getInstance(application).syncFactorForDeviceNow(finalState.id)
            }
        }
    }

    private fun handleItpmsAndPairingBroadcasts(originalState: DeviceUiData, finalState: DeviceUiData) {
        val wasUnpaired = originalState.isPaired && !finalState.isPaired
        val baselineReset = originalState.baselineCircumference != finalState.baselineCircumference &&
            (finalState.baselineCircumference ?: 0.0) <= 0.0
        if (wasUnpaired || baselineReset) {
            ItpmsCalibrationCarryOverStore.clearForDevice(application, finalState.id)
            if (wasUnpaired) {
                BANALServiceRepository.getExistingInstanceOrNull()?.onItpmsDeviceUnpairedOrDeleted(finalState.id)
            }
        }
        if (originalState.isPaired != finalState.isPaired) {
            if (!finalState.isPaired) {
                val mac = devicesDatabaseManager.getBluetoothMACAddress(finalState.id)
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
                    .forceDisconnectDevice(application, mac, null)
            }
            sendPairingChangedBroadcast(finalState.id, finalState.isPaired)
        }
        val polarChanged = originalState.polarLiveImuEnabled != finalState.polarLiveImuEnabled ||
            originalState.polarPpiEnabled != finalState.polarPpiEnabled
        if (polarChanged) {
            sendPolarLiveImuChangedBroadcast(finalState.id, finalState.polarLiveImuEnabled, finalState.polarPpiEnabled)
        }
        if (originalState.baselineCircumference != finalState.baselineCircumference) {
            notifyBaselineCircumferenceChanged(finalState.id)
        }
    }

    /** Returns an instantaneous snapshot of currently paired devices across all protocols. */
    fun getPairedDevices(): List<DeviceUiData> = _allDevices.value.filter { it.isPaired }

    /** Returns paired external (BLE/ANT+) devices subject to Free Core quota (REQ-SET-083, ATT-9931). */
    fun getPairedExternalDevices(): List<DeviceUiData> = _allDevices.value.filter {
        it.isPaired && SensorQuotaReconciliationManager.isExternalDevice(it)
    }

    /** Returns total count of paired devices across all protocols (quota uses [getPairedExternalDevices]). */
    fun getPairedDevicesCount(): Int = _allDevices.value.count { it.isPaired }

    /**
     * Atomically swaps pairing state between an existing paired device and a newly requested candidate (REQ-SET-084).
     *
     * @param unpairDeviceId Device to be unpaired.
     * @param pairDeviceId Device to be paired.
     */
    suspend fun swapPairedDevice(unpairDeviceId: Long, pairDeviceId: Long) {
        withContext(ioDispatcher) {
            val unpairDevice = getDeviceSnapshotById(unpairDeviceId)
            val pairDevice = getDeviceSnapshotById(pairDeviceId)
            if (unpairDevice != null && unpairDevice.isPaired) {
                updateDevice(unpairDevice.copy(isPaired = false))
            }
            if (pairDevice != null && !pairDevice.isPaired) {
                updateDevice(pairDevice.copy(isPaired = true))
            }
        }
    }

    /**
     * Reconciles paired external (BLE/ANT+) devices during subscription downgrade or pre-swap hardening
     * (REQ-SET-084.5, REQ-SET-084.6, ATT-9931).
     * Strictly unpairs only external BLE/ANT+ devices not contained in [keepDeviceIds]; internal
     * smartphone sensors ([Protocol.SMARTPHONE]) are NEVER unpaired. Preserves all device metadata
     * (calibration, equipment links, names).
     */
    suspend fun reconcilePairedDevices(keepDeviceIds: Set<Long>) {
        withContext(ioDispatcher) {
            val paired = getPairedDevices()
            for (device in paired) {
                if (SensorQuotaReconciliationManager.isExternalDevice(device) &&
                    device.id !in keepDeviceIds
                ) {
                    updateDevice(device.copy(isPaired = false))
                }
            }
        }
    }

    /**
     * A helper function to create a ContentValues object containing only the fields that have changed.
     */
    private fun createContentValuesForUpdate(
        original: DeviceUiData,
        final: DeviceUiData,
        preserveRunSpeedFallbackFactor: Boolean = false
    ): ContentValues = ContentValues().apply {
        if (original.deviceName != final.deviceName) {
            put(DevicesDatabaseManager.DevicesDbHelper.NAME, BleDisStringSanitizer.sanitize(final.deviceName) ?: "")
        }
        putBoolIfChanged(DevicesDatabaseManager.DevicesDbHelper.PAIRED, original.isPaired, final.isPaired)
        putCalibrationIfChanged(original, final, preserveRunSpeedFallbackFactor)
        putBoolIfChanged(
            DevicesDatabaseManager.DevicesDbHelper.POLAR_H10_OFFLINE_RECORDING,
            original.polarH10OfflineRecording,
            final.polarH10OfflineRecording
        )
        putBoolIfChanged(
            DevicesDatabaseManager.DevicesDbHelper.POLAR_LIVE_IMU_ENABLED,
            original.polarLiveImuEnabled,
            final.polarLiveImuEnabled
        )
        putBoolIfChanged(
            DevicesDatabaseManager.DevicesDbHelper.POLAR_PPI_ENABLED,
            original.polarPpiEnabled,
            final.polarPpiEnabled
        )
        putBoolIfChanged(
            DevicesDatabaseManager.DevicesDbHelper.FOOT_POD_AUTO_CALIBRATE,
            original.footPodAutoCalibrate,
            final.footPodAutoCalibrate
        )
    }

    private fun ContentValues.putBoolIfChanged(col: String, original: Boolean, final: Boolean) {
        if (original != final) put(col, if (final) 1 else 0)
    }

    private fun ContentValues.putCalibrationIfChanged(
        original: DeviceUiData,
        final: DeviceUiData,
        preserveRunSpeedFallbackFactor: Boolean
    ) {
        val skipFallback = final.deviceType == DeviceType.RUN_SPEED && preserveRunSpeedFallbackFactor
        val finalCalib = getAsCalibrationValue(final)
        if (!skipFallback && getAsCalibrationValue(original) != finalCalib) {
            put(DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR, finalCalib)
        }
        if (original.baselineCircumference != final.baselineCircumference) {
            put(DevicesDatabaseManager.DevicesDbHelper.BASELINE_CIRCUMFERENCE, final.baselineCircumference ?: 0.0)
        }
    }

    /**
     * Persists a manual foot pod calibration override or `1.000` reset (`REQ-SEN-044.3`, `.4`).
     * Routes to `FootPodCalibrationFactors(deviceId, activeShoeId)` without mutating `Devices.db`
     * sensor fallback when [activeShoeId] is non-null, or updates `Devices.db` sensor fallback when
     * [activeShoeId] is null. Always appends a history record and broadcasts
     * [BANALService.CALIBRATION_FACTOR_CHANGED].
     */
    suspend fun saveFootPodCalibration(
        deviceId: Long,
        activeShoeId: Long?,
        calibrationFactor: Double,
        isManualReset: Boolean,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        withContext(ioDispatcher) {
            val clamped = calibrationFactor.coerceIn(
                com.atrainingtracker.banalservice.odometry.FootPodCalibrator.MIN_CALIBRATION_FACTOR,
                com.atrainingtracker.banalservice.odometry.FootPodCalibrator.MAX_CALIBRATION_FACTOR
            )
            val source = if (isManualReset) {
                com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource.MANUAL_RESET
            } else {
                com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource.MANUAL_OVERRIDE
            }
            if (activeShoeId != null && activeShoeId > 0L) {
                equipmentRepository.recordFootPodCalibration(
                    deviceId = deviceId,
                    equipmentId = activeShoeId,
                    calibrationFactor = clamped,
                    timestampMs = timestampMs,
                    source = source,
                    workoutId = null,
                    qualifiedDistanceMeters = null,
                    updateActiveFactor = true
                )
            } else {
                devicesDatabaseManager.setCalibrationFactor(deviceId, clamped)
                equipmentRepository.recordFootPodCalibration(
                    deviceId = deviceId,
                    equipmentId = null,
                    calibrationFactor = clamped,
                    timestampMs = timestampMs,
                    source = source,
                    workoutId = null,
                    qualifiedDistanceMeters = null,
                    updateActiveFactor = false
                )
            }
            sendCalibrationChangedBroadcast(deviceId, clamped)
            runCatching {
                com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
                    .getInstance(application).syncFactorForDeviceNow(deviceId)
            }
            refreshDeviceFromDb(deviceId)
        }
    }

    /**
     * Persists a validated `0.5 mm`-resolution crank length (`110.0..237.5 mm`) for [deviceId]
     * strictly upon hardware `SUCCESS` and atomically updates the in-memory `_allDevices` cache
     * (`REQ-CON-083.3`, `REQ-UI-2813.1`).
     */
    override suspend fun updateCrankLengthMm(
        deviceId: Long,
        crankLengthMm: Double?
    ): Boolean = withContext(ioDispatcher) {
        val normalized = crankLengthMm?.let {
            if (!DevicesDatabaseMigrationV20Helper.isValidCrankLengthMm(it)) return@withContext false
            DevicesDatabaseMigrationV20Helper.normalizeCrankLengthMm(it)
        }
        val updated = DevicesDatabaseMigrationV20Helper.setCrankLengthMm(devicesDatabaseManager, deviceId, normalized)
        if (updated) {
            _allDevices.update { currentList ->
                currentList.map { if (it.id == deviceId) it.copy(crankLengthMm = normalized) else it }
            }
        }
        updated
    }

    /**
     * Arms silent next-ride iTPMS baseline calibration in `Devices.db` by persisting
     * [DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION] (`REQ-SEN-036.4`, `ATT-9948`).
     * When [circumferenceMm] is provided (`> 0`), also synchronizes `CALIBRATION_FACTOR` and dispatches
     * [BANALService.CALIBRATION_FACTOR_CHANGED] so draft tire-size edits stay persisted.
     */
    suspend fun resetTirePressureBaseline(deviceId: Long, circumferenceMm: Int? = null) {
        withContext(ioDispatcher) {
            if (circumferenceMm != null && circumferenceMm > 0) {
                val circumferenceMeters = circumferenceMm / 1000.0
                devicesDatabaseManager.resetBaselineCircumferenceWithCalibration(deviceId, circumferenceMeters)
                sendCalibrationChangedBroadcast(deviceId, circumferenceMeters)
            } else {
                devicesDatabaseManager.resetBaselineCircumference(deviceId)
            }
            ItpmsCalibrationCarryOverStore.clearForDevice(application, deviceId)
            notifyBaselineCircumferenceChanged(deviceId)
            refreshDeviceFromDb(deviceId)
        }
    }

    /**
     * Helper to get the canonical calibration value (in meters or as a factor) from a DeviceUiData object.
     */
    private fun getAsCalibrationValue(data: DeviceUiData): Double? {
        return when (data.deviceType) {
            DeviceType.BIKE_SPEED, DeviceType.BIKE_SPEED_AND_CADENCE, DeviceType.BIKE_POWER ->
                data.wheelCircumference?.div(1000.0)
            DeviceType.RUN_SPEED -> data.calibrationFactor
            else -> null
        }
    }

    fun deleteDevice(deviceId: Long) {
        repositoryScope.launch {
            val mac = withContext(ioDispatcher) {
                devicesDatabaseManager.getBluetoothMACAddress(deviceId)
            }
            sendPairingChangedBroadcast(deviceId, false)
            runCatching {
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
                    .forceDisconnectDevice(application, mac, null)
            }
            withContext(ioDispatcher) {
                runCatching { ItpmsCalibrationCarryOverStore.clearForDevice(application, deviceId) }
                runCatching { equipmentDbHelper.deleteFootPodCalibrationForDevice(deviceId) }
                runCatching { equipmentDbHelper.removeAllLinksForDevice(deviceId) }
                    .onFailure { err ->
                        runCatching { Log.w(TAG, "Error removing links for device $deviceId: ${err.message}") }
                    }
                devicesDatabaseManager.deleteDevice(deviceId)
            }
            BANALServiceRepository.getExistingInstanceOrNull()?.onItpmsDeviceUnpairedOrDeleted(deviceId)
            EquipmentRepository.notifyEquipmentLinksChanged(null)
            loadAllDevices()
        }
    }


    fun sendPairingChangedBroadcast(deviceId: Long, paired: Boolean) {
        val intent = Intent(BANALService.PAIRING_CHANGED)
            .putExtra(BANALService.DEVICE_ID, deviceId)
            .putExtra(BANALService.PAIRED, paired)
            .setPackage(application.getPackageName())
        application.sendBroadcast(intent)
    }

    fun sendCalibrationChangedBroadcast(deviceId: Long, newCalibrationFactor: Double?) {
        if (newCalibrationFactor != null) {
            val intent = Intent(BANALService.CALIBRATION_FACTOR_CHANGED)
                .putExtra(BANALService.DEVICE_ID, deviceId)
                .putExtra(BANALService.CALIBRATION_FACTOR, newCalibrationFactor)
                .setPackage(application.getPackageName())
            application.sendBroadcast(intent)
        }
    }

    /**
     * Notifies [DeviceManager] that [DeviceUiData.polarLiveImuEnabled] or
     * [DeviceUiData.polarPpiEnabled] changed so an active Polar HRM session can perform an
     * ordered live handoff (`REQ-CON-050.1`, `REQ-SET-155.4`).
     */
    fun sendPolarLiveImuChangedBroadcast(
        deviceId: Long,
        enabled: Boolean,
        ppiEnabled: Boolean = false
    ) {
        val intent = Intent(BANALService.POLAR_LIVE_IMU_CHANGED)
            .putExtra(BANALService.DEVICE_ID, deviceId)
            .putExtra(BANALService.POLAR_LIVE_IMU_ENABLED, enabled)
            .putExtra(BANALService.POLAR_PPI_ENABLED, ppiEnabled)
            .setPackage(application.getPackageName())
        application.sendBroadcast(intent)
    }

    /**
     * Notifies an active `BTLEBikePowerDevice` instance that the persisted per-device pedal power
     * balance scaling mode changed so live `0x2A63` decoding updates immediately (`REQ-CON-084.3`).
     */
    fun sendPowerBalanceScaleChangedBroadcast(deviceId: Long, mode: BlePowerBalanceScaleMode) {
        val intent = Intent(BikePowerSensorsHelper.ACTION_POWER_BALANCE_SCALE_CHANGED)
            .putExtra(BANALService.DEVICE_ID, deviceId)
            .putExtra(BikePowerSensorsHelper.EXTRA_POWER_BALANCE_SCALE_MODE, mode.storageCode)
            .setPackage(application.getPackageName())
        application.sendBroadcast(intent)
    }

    fun getActiveDeviceIdsForWorkout(workoutId: Long): List<Long> {
        return com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper.getInstance(application)
            .getDatabaseIdsOfActiveDevices(workoutId)
    }

    fun recordActiveDevice(workoutId: Long, deviceId: Long) {
        com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper.getInstance(application)
            .addActiveDevice(workoutId, deviceId)
    }

    override fun isANTDeviceInDB(deviceType: DeviceType, antDeviceNumber: Int): Boolean =
        devicesDatabaseManager.isANTDeviceInDB(deviceType, antDeviceNumber)

    override fun insertNewAntDeviceIntoDB(
        deviceType: DeviceType,
        displayName: String,
        antDeviceNumber: Int,
        paired: Boolean,
        manufacturer: String?,
        batteryPercentage: Int
    ): Long = devicesDatabaseManager.insertNewAntDeviceIntoDB(
        deviceType, displayName, antDeviceNumber, paired, manufacturer, batteryPercentage
    )

    override fun getDeviceId(deviceType: DeviceType, antDeviceNumber: Int): Long =
        devicesDatabaseManager.getDeviceId(deviceType, antDeviceNumber)

    override fun getDeviceId(deviceType: DeviceType, btAddress: String): Long =
        devicesDatabaseManager.getDeviceId(deviceType, btAddress)

    override fun setManufacturerName(deviceId: Long, manufacturer: String?) {
        devicesDatabaseManager.setManufacturerName(deviceId, manufacturer)
    }

    override fun setBatteryPercentage(deviceId: Long, batteryPercentage: Int) {
        devicesDatabaseManager.setBatteryPercentage(deviceId, batteryPercentage)
    }

    override fun isBluetoothDeviceInDB(deviceType: DeviceType, btAddress: String): Boolean =
        devicesDatabaseManager.isBluetoothDeviceInDB(deviceType, btAddress)

    override fun insertNewBluetoothDeviceIntoDB(
        deviceType: DeviceType,
        btAddress: String,
        name: String,
        manufacturer: String?,
        batteryPercentage: Int,
        paired: Boolean
    ): Long = devicesDatabaseManager.insertNewBluetoothDeviceIntoDB(
        deviceType, btAddress, name, manufacturer, batteryPercentage, paired
    )

    override fun ensureSmartphoneDeviceExists(deviceType: DeviceType, paired: Boolean, name: String) {
        devicesDatabaseManager.ensureSmartphoneDeviceExists(deviceType, name, paired)
    }

    fun getSmartphoneDeviceId(deviceType: DeviceType): Long =
        devicesDatabaseManager.getSmartphoneDeviceId(deviceType)

    override fun getSpeedAndLocationGPSDeviceId(): Long =
        devicesDatabaseManager.speedAndLocationGPSDeviceId

    override fun getSpeedAndLocationGoogleFusedDeviceId(): Long =
        devicesDatabaseManager.speedAndLocationGoogleFusedDeviceId

    /** Returns the canonical unified ATT-Fused smartphone device row ID, or -1 if absent. */
    override fun getAttFusedDeviceId(): Long =
        devicesDatabaseManager.attFusedDeviceId

    fun getSpeedAndLocationAttFusedDeviceId(): Long =
        devicesDatabaseManager.speedAndLocationAttFusedDeviceId

    fun getAltitudeAndSlopeAttFusedDeviceId(): Long =
        devicesDatabaseManager.altitudeAndSlopeAttFusedDeviceId

    /** Returns the device row ID for the smartphone barometric altitude device, or -1 if absent. */
    @Suppress("DEPRECATION")
    fun getAltitudeFromPressureDeviceId(): Long =
        devicesDatabaseManager.altitudeFromPressureDeviceId

    fun hasPairedWheelSpeedSensor(): Boolean =
        devicesDatabaseManager.hasPairedWheelSpeedSensor()

    override fun getProtocol(deviceId: Long): Protocol? =
        devicesDatabaseManager.getProtocol(deviceId)

    override fun getAntDeviceNumber(deviceId: Long): Int =
        devicesDatabaseManager.getAntDeviceNumber(deviceId)

    override fun getBluetoothMACAddress(deviceId: Long): String? =
        devicesDatabaseManager.getBluetoothMACAddress(deviceId)

    /**
     * Returns true when [deviceId] requires [PolarOnlineStreamingBridge] on Android 13+
     * (`polarLiveImuEnabled` for H10/Verity Sense, or `polarPpiEnabled` for Verity Sense; `REQ-SET-155.2`).
     */
    override fun isPolarLiveImuBridgeEligible(deviceId: Long, btAddress: String?): Boolean =
        com.atrainingtracker.banalservice.database.DevicesDatabaseMigrationV21Helper
            .isPolarBridgeEligible(application, devicesDatabaseManager, deviceId, btAddress)

    override fun isPolarLiveImuEnabled(deviceId: Long): Boolean =
        devicesDatabaseManager.isPolarLiveImuEnabled(deviceId)

    override fun isPolarPpiEnabled(deviceId: Long): Boolean =
        com.atrainingtracker.banalservice.database.DevicesDatabaseMigrationV21Helper
            .isPolarPpiEnabled(devicesDatabaseManager, deviceId)

    /**
     * Checks live persistence in `Devices.db` to determine whether the target Polar sensor for an
     * Aftermath offline retry sync is currently paired (`REQ-SET-125.1`, `ATT-9509`).
     *
     * Explicitly checks `isPaired(dev.id)` (`PAIRED > 0`) rather than trusting unfiltered cache rows.
     * When [polarDeviceId] is non-blank, matches strictly against the target sensor's MAC address,
     * persisted 8-hex Polar ID, extracted Polar ID, or device name so a paired sibling Polar sensor
     * never masks an unpaired target. Strictly when [polarDeviceId] is null or blank, falls back to
     * matching any paired BLE HRM of the requested Polar family (`isVeritySense`) using `name`,
     * `manufacturer`, and MAC capability metadata.
     */
    fun isPolarRetrySensorPaired(polarDeviceId: String?, isVeritySense: Boolean): Boolean {
        val targetId = polarDeviceId?.trim()?.takeIf { it.isNotEmpty() }
        val devices = devicesDatabaseManager.allDevicesForCache.orEmpty()
        return devices.any { dev ->
            if (dev.type != DeviceType.HRM || dev.protocol != Protocol.BLUETOOTH_LE) {
                return@any false
            }
            if (!devicesDatabaseManager.isPaired(dev.id)) {
                return@any false
            }
            val mac = devicesDatabaseManager.getBluetoothMACAddress(dev.id)
            val name = dev.name ?: ""
            if (targetId != null) {
                val storedPolarId = PolarOfflineCapabilityStore.getPolarDeviceId(application, mac)
                val extractedPolarId = if (!mac.isNullOrBlank()) {
                    PolarOfflineGattCoordinator.extractPolarId(application, name, mac)
                } else {
                    null
                }
                PolarOfflineGattCoordinator.matchesDeviceIdentifier(mac, targetId) ||
                    PolarOfflineGattCoordinator.matchesDeviceIdentifier(storedPolarId, targetId) ||
                    PolarOfflineGattCoordinator.matchesDeviceIdentifier(extractedPolarId, targetId) ||
                    name.contains(targetId, ignoreCase = true)
            } else {
                val manufacturer = devicesDatabaseManager.getManufacturerName(dev.id) ?: ""
                if (isVeritySense) {
                    PolarOfflineGattCoordinator.isPolarVeritySenseDevice(
                        context = application,
                        name = name,
                        manufacturer = manufacturer,
                        macAddress = mac
                    )
                } else {
                    PolarOfflineGattCoordinator.isPolarH10Device(
                        context = application,
                        name = name,
                        manufacturer = manufacturer,
                        macAddress = mac
                    )
                }
            }
        }
    }

    override fun getPairedRemoteDeviceRecords(protocol: Protocol): List<PairedRemoteDeviceRecord> =
        devicesDatabaseManager.getPairedRemoteDevices(protocol)

    fun getPairedRemoteDevices(protocol: Protocol): List<PairedRemoteDeviceDto> =
        devicesDatabaseManager.getPairedRemoteDevices(protocol).map {
            PairedRemoteDeviceDto(it.id, it.isPaired, it.deviceType, it.antDeviceNumber, it.btAddress)
        }
}