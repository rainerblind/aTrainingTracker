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

package com.atrainingtracker.trainingtracker.ui.equipment

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.tpms.ItpmsCalibrationCarryOverStore
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.banalservice.ui.devices.devicedata.isWheelSpeedSensor
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsPeriodHelper
import com.atrainingtracker.trainingtracker.monetization.GarageLeagueDetector
import com.atrainingtracker.trainingtracker.monetization.GarageNudgeEvent
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class EquipmentItem(
    val id: Long,
    val name: String,
    val linkedDeviceIds: List<Long>,
    val linkedDeviceNames: String,
    val linkedSportTypeIds: List<Long>,
    val linkedSportTypeNames: String,
    val frameType: Int,
    val stravaName: String?,
    val stravaId: String?,
    val isRetired: Boolean = false,
    val firstUsed: String?,
    val lastUsed: String?,
    val statsData: StatsData,
    val linkedDeviceWheelPositions: Map<Long, WheelPosition> = emptyMap(),
    val sportType: BSportType = if (frameType > 0) BSportType.BIKE else BSportType.RUN,
) {
    val isBike: Boolean get() = sportType == BSportType.BIKE
}

/**
 * ViewModel for managing equipment items (Bikes and Shoes), their linked sensors and sport types,
 * and associated usage statistics (REQ-UI-158, REQ-UI-160, ATT-1309).
 *
 * Implements self-initialization upon construction and reactive observation of Strava
 * equipment synchronization completion, ensuring UI views remain up-to-date without
 * requiring manual polling or external fragment triggers.
 *
 * @param application The Android Application instance.
 * @param ioDispatcher CoroutineDispatcher for offloading repository queries.
 * @param equipmentRepository Single source of truth for equipment and link management.
 * @param sportTypesRepository Single source of truth for sport types.
 * @param deviceDataRepository Single source of truth for paired devices and sensors.
 * @param workoutRepository Single source of truth for workout summaries and equipment stats.
 * @param syncStatusFlow StateFlow emitting boolean indicator of active Strava equipment synchronization.
 */
class EquipmentViewModel @JvmOverloads constructor(
    application: Application,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val equipmentRepository: EquipmentRepository? = null,
    private val sportTypesRepository: SportTypesRepository? = null,
    private val deviceDataRepository: DeviceDataRepository? = null,
    private val workoutRepository: WorkoutRepository? = null,
    private val syncStatusFlow: StateFlow<Boolean> = EquipmentRepository.isSyncing,
    private val garageLeagueDetector: GarageLeagueDetector = GarageLeagueDetector(application)
) : AndroidViewModel(application) {

    private val effectiveEquipmentRepo: EquipmentRepository by lazy {
        equipmentRepository ?: EquipmentRepository.getInstance(application)
    }
    private val effectiveSportRepo: SportTypesRepository by lazy {
        sportTypesRepository ?: SportTypesRepository.getInstance(application)
    }
    private val effectiveDeviceRepo: DeviceDataRepository by lazy {
        deviceDataRepository ?: DeviceDataRepository.getInstance(application)
    }
    private val effectiveWorkoutRepo: WorkoutRepository by lazy {
        workoutRepository ?: WorkoutRepository.getInstance(application)
    }

    private val _garageNudgeEvent = MutableStateFlow<GarageNudgeEvent?>(null)
    val garageNudgeEvent: StateFlow<GarageNudgeEvent?> = _garageNudgeEvent

    private val _bikes = MutableStateFlow<List<EquipmentItem>>(emptyList())
    val bikes: StateFlow<List<EquipmentItem>> = _bikes

    private val _shoes = MutableStateFlow<List<EquipmentItem>>(emptyList())
    val shoes: StateFlow<List<EquipmentItem>> = _shoes

    private val _allRemoteSensors = MutableStateFlow<List<SimpleSensorInfo>>(emptyList())
    val allRemoteSensors: StateFlow<List<SimpleSensorInfo>> = _allRemoteSensors

    private val _bikeSensors = MutableStateFlow<List<SimpleSensorInfo>>(emptyList())
    val bikeSensors: StateFlow<List<SimpleSensorInfo>> = _bikeSensors

    private val _shoeSensors = MutableStateFlow<List<SimpleSensorInfo>>(emptyList())
    val shoeSensors: StateFlow<List<SimpleSensorInfo>> = _shoeSensors

    val runSensors: StateFlow<List<SimpleSensorInfo>> = _shoeSensors

    private val _selectedCircumferenceHistory = MutableStateFlow<List<WheelCircumferenceRecord>>(emptyList())
    val selectedCircumferenceHistory: StateFlow<List<WheelCircumferenceRecord>> = _selectedCircumferenceHistory

    private val _selectedFootPodCalibrationHistory =
        MutableStateFlow<List<FootPodCalibrationRecord>>(emptyList())
    val selectedFootPodCalibrationHistory: StateFlow<List<FootPodCalibrationRecord>> =
        _selectedFootPodCalibrationHistory

    private val _bikeSportTypes = MutableStateFlow<List<SimpleSportTypeInfo>>(emptyList())
    val bikeSportTypes: StateFlow<List<SimpleSportTypeInfo>> = _bikeSportTypes

    private val _runSportTypes = MutableStateFlow<List<SimpleSportTypeInfo>>(emptyList())
    val runSportTypes: StateFlow<List<SimpleSportTypeInfo>> = _runSportTypes

    private val _detailedStatsSheet = MutableStateFlow<Pair<String, List<StatsData>>?>(null)
    val detailedStatsSheet: StateFlow<Pair<String, List<StatsData>>?> = _detailedStatsSheet

    private val statsLock = Any()
    private var statsLoadJob: Job? = null
    private var statsLoadGeneration: Long = 0L

    private val historyLock = Any()
    private var observedHistoryEquipmentId: Long? = null
    private var historyLoadJob: Job? = null
    private var historyLoadGeneration: Long = 0L

    private val footPodHistoryLock = Any()
    private var observedFootPodEquipmentId: Long? = null
    private var footPodHistoryLoadJob: Job? = null
    private var footPodHistoryLoadGeneration: Long = 0L

    val bikeSensorsList: List<SimpleSensorInfo>
        get() = _bikeSensors.value

    val runSensorsList: List<SimpleSensorInfo>
        get() = _shoeSensors.value

    @Volatile
    private var loadJob: Job? = null

    init {
        loadEquipment()
        observeSyncStatus()
        observeExternalEquipmentLinks()
        observeWorkoutMutations()
        observeSportTypesChanged()
        observeCircumferenceHistoryChanges()
        observeFootPodCalibrationHistoryChanges()
    }

    private fun observeCircumferenceHistoryChanges() {
        viewModelScope.launch(ioDispatcher) {
            EquipmentRepository.circumferenceHistoryChanged.collect { changedId ->
                val observedId = synchronized(historyLock) { observedHistoryEquipmentId }
                if (observedId != null && (changedId == null || changedId == observedId)) {
                    refreshObservedCircumferenceHistory(observedId)
                }
            }
        }
    }

    private fun observeFootPodCalibrationHistoryChanges() {
        viewModelScope.launch(ioDispatcher) {
            EquipmentRepository.footPodCalibrationHistoryChanged.collect { changedId ->
                val observedId = synchronized(footPodHistoryLock) { observedFootPodEquipmentId }
                if (observedId != null && (changedId == null || changedId == observedId)) {
                    refreshObservedFootPodCalibrationHistory(observedId)
                }
            }
        }
    }

    private fun observeSportTypesChanged() {
        viewModelScope.launch(ioDispatcher) {
            SportTypesRepository.sportTypesChanged.collect {
                loadEquipment()
            }
        }
    }

    private fun observeWorkoutMutations() {
        viewModelScope.launch(ioDispatcher) {
            effectiveWorkoutRepo.workoutMutationEvents.collect {
                loadEquipment()
            }
        }
    }

    /**
     * Observes external equipment link changes (e.g. from Sensor Settings / EditDeviceDialog)
     * and reactively reloads equipment data (REQ-UI-257).
     */
    private fun observeExternalEquipmentLinks() {
        viewModelScope.launch(ioDispatcher) {
            EquipmentRepository.equipmentLinksChanged.collect {
                loadEquipment()
            }
        }
    }

    /**
     * Observes the equipment synchronization state flow in [viewModelScope].
     * Triggers a reload if and only if the sync status transitions from true to false
     * (falling edge), indicating a background Strava sync has finished.
     */
    private fun observeSyncStatus() {
        viewModelScope.launch(ioDispatcher) {
            var wasSyncing = false
            syncStatusFlow.collect { syncing ->
                if (wasSyncing && !syncing) {
                    loadEquipment()
                }
                wasSyncing = syncing
            }
        }
    }

    /**
     * Loads equipment items asynchronously from SQLite and updates [_bikes] and [_shoes] StateFlows.
     * Cancels any pending prior job to prevent overlapping or stale writes during rapid successive trigger events.
     */
    @Synchronized
    fun loadEquipment() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch(ioDispatcher) {
            val cachedDevicesById = buildCachedDeviceMap()
            val remoteSensors = effectiveDeviceRepo.allRemoteSensors
            val remoteSensorsById = remoteSensors.associateBy { it.id }
            _bikes.value = fetchEquipmentItems(BSportType.BIKE, cachedDevicesById, remoteSensorsById)
            _shoes.value = fetchEquipmentItems(BSportType.RUN, cachedDevicesById, remoteSensorsById)
            _allRemoteSensors.value = remoteSensors
            _bikeSensors.value = filterAndSortMatrixSensors(remoteSensors, isBike = true)
            _shoeSensors.value = filterAndSortMatrixSensors(remoteSensors, isBike = false)
            _bikeSportTypes.value = effectiveSportRepo.getSportTypes(BSportType.BIKE)
            _runSportTypes.value = effectiveSportRepo.getSportTypes(BSportType.RUN)
        }
    }

    private fun buildCachedDeviceMap(): Map<Long, DeviceUiData> = runCatching {
        effectiveDeviceRepo.allDevices.value.associateBy { it.id }
    }.getOrDefault(emptyMap())

    private fun fetchEquipmentItems(
        sportType: BSportType,
        cachedDevicesById: Map<Long, DeviceUiData>,
        remoteSensorsById: Map<Long, SimpleSensorInfo>
    ): List<EquipmentItem> {
        val equipmentDataList = effectiveEquipmentRepo.getEquipmentItems(sportType)
        return equipmentDataList.map { data ->
            // Resolve linked sensors (ignoring stale links for Smartphone / HRM devices, REQ-UI-2808)
            val (linkedDeviceIds, wheelPositions) = filterLinkableDevices(
                deviceIds = effectiveEquipmentRepo.getDeviceIdsForEquipment(data.id),
                wheelPositions = effectiveEquipmentRepo.getDeviceWheelPositionsForEquipment(data.id),
                cachedDevicesById = cachedDevicesById,
                remoteSensorsById = remoteSensorsById
            )
            val sensorNames = linkedDeviceIds.mapNotNull { deviceId ->
                effectiveDeviceRepo.getDeviceName(deviceId)
            }.joinToString(", ")

            val linkedSportTypeIds = effectiveEquipmentRepo.getSportTypeIdsForEquipment(data.id)
            val sportTypeNames = linkedSportTypeIds.mapNotNull { sportId ->
                effectiveSportRepo.getUIName(sportId)
            }.joinToString(", ")
            Log.i("EquipmentViewModel", "${data.id} ${data.name}: $sportTypeNames")

            val stats = effectiveWorkoutRepo.getEquipmentStats(data.id)

            EquipmentItem(
                id = data.id,
                name = data.name,
                linkedDeviceIds = linkedDeviceIds,
                linkedDeviceNames = sensorNames,
                linkedSportTypeIds = linkedSportTypeIds,
                linkedSportTypeNames = sportTypeNames,
                frameType = data.frameType,
                stravaName = data.stravaName,
                stravaId = data.stravaId,
                isRetired = data.isRetired,
                firstUsed = stats.firstUsage?.substringBefore(" "),
                lastUsed = stats.lastUsage?.substringBefore(" "),
                statsData = StatsData.fromDatabase(
                    primaryTitle = data.name,
                    secondaryTitle = getApplication<Application>().getString(R.string.stats_total),
                    stats = stats,
                    equipmentId = data.id
                ),
                linkedDeviceWheelPositions = wheelPositions,
                sportType = data.sportType
            )
        }
    }

    private fun filterAndSortMatrixSensors(
        remoteSensors: List<SimpleSensorInfo>,
        isBike: Boolean
    ): List<SimpleSensorInfo> {
        val sport = if (isBike) BSportType.BIKE else BSportType.RUN
        val filtered = remoteSensors.filter { sensor ->
            val sportCompatible = if (isBike) {
                DeviceDataRepository.isBikeSensor(sensor.deviceType)
            } else {
                DeviceDataRepository.isRunSensor(sensor.deviceType)
            } || DeviceDataRepository.isSharedSensor(sensor.deviceType)
            DeviceDataRepository.supportsEquipmentLinking(null, sensor.deviceType) && sportCompatible
        }
        return EquipmentSensorOrdering.sortSensors(filtered, sport)
    }

    private fun isLinkingDisallowedOnIo(
        sensorId: Long,
        cachedDevicesById: Map<Long, DeviceUiData> = buildCachedDeviceMap(),
        remoteSensorsById: Map<Long, SimpleSensorInfo> = _allRemoteSensors.value.associateBy { it.id }
    ): Boolean = runCatching {
        val cached = cachedDevicesById[sensorId]
        val remoteType = remoteSensorsById[sensorId]?.deviceType
        when {
            cached != null -> !DeviceDataRepository.supportsEquipmentLinking(cached.protocol, cached.deviceType)
            remoteType != null -> !DeviceDataRepository.supportsEquipmentLinking(null, remoteType)
            else -> {
                // Cold-start fallback when allDevices/allRemoteSensors are not hydrated yet; runs on ioDispatcher.
                val protocol = runCatching { effectiveDeviceRepo.getProtocol(sensorId) }
                    .getOrNull()
                    ?.takeIf { candidate -> Protocol.entries.any { it === candidate } }
                val deviceType = runCatching { effectiveDeviceRepo.getDeviceType(sensorId) }
                    .getOrNull()
                    ?.takeIf { candidate -> DeviceType.entries.any { it === candidate } }
                when {
                    protocol == Protocol.SMARTPHONE -> true
                    deviceType == null || deviceType == DeviceType.DUMMY -> false
                    else -> !DeviceDataRepository.supportsEquipmentLinking(protocol, deviceType)
                }
            }
        }
    }.getOrDefault(false)

    private fun filterLinkableDevices(
        deviceIds: List<Long>,
        wheelPositions: Map<Long, WheelPosition> = emptyMap(),
        cachedDevicesById: Map<Long, DeviceUiData> = buildCachedDeviceMap(),
        remoteSensorsById: Map<Long, SimpleSensorInfo> = _allRemoteSensors.value.associateBy { it.id }
    ): Pair<List<Long>, Map<Long, WheelPosition>> {
        val allowedIds = deviceIds.filterNot {
            isLinkingDisallowedOnIo(it, cachedDevicesById, remoteSensorsById)
        }
        val allowedWheelPositions = wheelPositions.filterKeys {
            !isLinkingDisallowedOnIo(it, cachedDevicesById, remoteSensorsById)
        }
        return allowedIds to allowedWheelPositions
    }

    /**
     * Atomically toggles a link between an equipment item and a remote sensor (REQ-UI-256).
     * Updates SQLite LINKS table immediately and reactively refreshes equipment state.
     * Rejects linking excluded sensors (Smartphone / HRM) while permitting stale unlinks (`isLinked = false`).
     *
     * @param equipmentId ID of the equipment (bike or shoe)
     * @param sensorId ID of the sensor device
     * @param isLinked True to establish link, false to unlink
     */
    fun setSensorLink(
        equipmentId: Long,
        sensorId: Long,
        isLinked: Boolean
    ) {
        viewModelScope.launch(ioDispatcher) {
            if (isLinked && isLinkingDisallowedOnIo(sensorId)) return@launch
            effectiveEquipmentRepo.setDeviceLink(equipmentId, sensorId, isLinked)
            loadEquipment()
        }
    }

    fun setSensorLink(
        equipmentId: Long,
        sensorId: Long,
        isLinked: Boolean,
        wheelPosition: WheelPosition
    ) {
        viewModelScope.launch(ioDispatcher) {
            if (isLinked && isLinkingDisallowedOnIo(sensorId)) return@launch
            effectiveEquipmentRepo.setDeviceLink(equipmentId, sensorId, isLinked, wheelPosition)
            loadEquipment()
        }
    }

    /**
     * REQ-SEN-029.2: Updates a wheel speed sensor link with automatic conflict resolution/swap.
     */
    fun setWheelSensorLink(
        equipmentId: Long,
        sensorId: Long,
        wheelPosition: WheelPosition,
        swapConflict: Boolean = true
    ) {
        viewModelScope.launch(ioDispatcher) {
            if (isLinkingDisallowedOnIo(sensorId)) return@launch
            effectiveEquipmentRepo.setWheelSensorLink(equipmentId, sensorId, wheelPosition, swapConflict)
            loadEquipment()
        }
    }

    /**
     * REQ-SEN-029.2: Updates the wheel position of an existing linked sensor.
     */
    fun updateDeviceLinkWheelPosition(
        equipmentId: Long,
        sensorId: Long,
        wheelPosition: WheelPosition
    ) {
        viewModelScope.launch(ioDispatcher) {
            effectiveEquipmentRepo.updateDeviceLinkWheelPosition(equipmentId, sensorId, wheelPosition)
            loadEquipment()
        }
    }

    /**
     * REQ-SEN-030.3: Returns the chronological wheel circumference history for an equipment item.
     */
    fun getCircumferenceHistory(equipmentId: Long): List<WheelCircumferenceRecord> {
        return effectiveEquipmentRepo.getCircumferenceHistory(equipmentId)
    }

    /**
     * Starts reactive off-main-thread observation of [WheelCircumferenceRecord] history for
     * [equipmentId] (`REQ-SEN-038.3`, `REQ-UI-2817.2`), immediately clearing prior bike data when
     * switching or closing and guarding job ownership under [historyLock].
     */
    fun observeCircumferenceHistory(equipmentId: Long?) {
        val targetId = equipmentId?.takeIf { it > 0L }
        synchronized(historyLock) {
            val previousId = observedHistoryEquipmentId
            observedHistoryEquipmentId = targetId
            historyLoadGeneration++
            historyLoadJob?.cancel()
            historyLoadJob = null
            if (targetId == null || targetId != previousId) {
                _selectedCircumferenceHistory.value = emptyList()
            }
            if (targetId != null) {
                launchCircumferenceHistoryLoadLocked(targetId, historyLoadGeneration)
            }
        }
    }

    private fun refreshObservedCircumferenceHistory(equipmentId: Long) {
        synchronized(historyLock) {
            if (observedHistoryEquipmentId != equipmentId) return
            historyLoadGeneration++
            historyLoadJob?.cancel()
            launchCircumferenceHistoryLoadLocked(equipmentId, historyLoadGeneration)
        }
    }

    private fun launchCircumferenceHistoryLoadLocked(equipmentId: Long, generation: Long) {
        historyLoadJob = viewModelScope.launch(ioDispatcher) {
            val records = effectiveEquipmentRepo.getCircumferenceHistory(equipmentId)
            synchronized(historyLock) {
                if (observedHistoryEquipmentId == equipmentId && historyLoadGeneration == generation) {
                    _selectedCircumferenceHistory.value = records
                }
            }
        }
    }

    /**
     * Starts reactive off-main-thread observation of [FootPodCalibrationRecord] history for a
     * running shoe [equipmentId] (`REQ-SEN-044.5`, `REQ-UI-2817.2`), clearing prior shoe data on
     * switch/close and guarding job ownership under [footPodHistoryLock].
     */
    fun observeFootPodCalibrationHistory(equipmentId: Long?) {
        val targetId = equipmentId?.takeIf { it > 0L }
        synchronized(footPodHistoryLock) {
            val previousId = observedFootPodEquipmentId
            observedFootPodEquipmentId = targetId
            footPodHistoryLoadGeneration++
            footPodHistoryLoadJob?.cancel()
            footPodHistoryLoadJob = null
            if (targetId == null || targetId != previousId) {
                _selectedFootPodCalibrationHistory.value = emptyList()
            }
            if (targetId != null) {
                launchFootPodHistoryLoadLocked(targetId, footPodHistoryLoadGeneration)
            }
        }
    }

    private fun refreshObservedFootPodCalibrationHistory(equipmentId: Long) {
        synchronized(footPodHistoryLock) {
            if (observedFootPodEquipmentId != equipmentId) return
            footPodHistoryLoadGeneration++
            footPodHistoryLoadJob?.cancel()
            launchFootPodHistoryLoadLocked(equipmentId, footPodHistoryLoadGeneration)
        }
    }

    private fun launchFootPodHistoryLoadLocked(equipmentId: Long, generation: Long) {
        footPodHistoryLoadJob = viewModelScope.launch(ioDispatcher) {
            val records = effectiveEquipmentRepo.getFootPodCalibrationHistoryForEquipment(equipmentId)
            synchronized(footPodHistoryLock) {
                if (observedFootPodEquipmentId == equipmentId && footPodHistoryLoadGeneration == generation) {
                    _selectedFootPodCalibrationHistory.value = records
                }
            }
        }
    }

    /**
     * REQ-SEN-030.4, REQ-SEN-036.4, REQ-SEN-038.3: Arms silent next-ride iTPMS baseline calibration
     * for all wheel-capable sensors linked to [equipmentId] without writing nominal circumference
     * values or mutating non-wheel sensors (HRM, cadence-only, radar), then reactively refreshes
     * [selectedCircumferenceHistory] in-place.
     */
    @Suppress("UNUSED_PARAMETER")
    fun resetCircumferenceBaseline(equipmentId: Long, baselineFrontMm: Int = 2105, baselineRearMm: Int = 2105) {
        viewModelScope.launch(ioDispatcher) {
            val linkedDeviceIds = effectiveEquipmentRepo.getDeviceIdsForEquipment(equipmentId)
            val wheelPositions = effectiveEquipmentRepo.getDeviceWheelPositionsForEquipment(equipmentId)
            val sensorTypesById = _allRemoteSensors.value.associate { it.id to it.deviceType }
            val wheelCapableIds = linkedDeviceIds.filter { devId ->
                isWheelCapableLinkedSensor(devId, sensorTypesById, wheelPositions)
            }
            ItpmsCalibrationCarryOverStore.clearForEquipment(getApplication(), equipmentId)
            BANALServiceRepository.getExistingInstanceOrNull()?.onItpmsEquipmentCarryOverCleared(equipmentId)
            for (deviceId in wheelCapableIds) {
                effectiveDeviceRepo.resetTirePressureBaseline(deviceId, null)
            }
            loadEquipment()
            refreshObservedCircumferenceHistory(equipmentId)
        }
    }

    private fun isWheelCapableLinkedSensor(
        deviceId: Long,
        sensorTypesById: Map<Long, DeviceType?>,
        wheelPositions: Map<Long, WheelPosition>
    ): Boolean {
        val snapshot = effectiveDeviceRepo.getDeviceSnapshotById(deviceId)
        val knownType = sensorTypesById[deviceId]
        val assignedPos = wheelPositions[deviceId]
        return when {
            snapshot != null -> isWheelSpeedSensor(snapshot.deviceType) || (
                snapshot.deviceType == DeviceType.BIKE_POWER && (
                    snapshot.powerFeatures?.wheelRevolutionDataSupported == true ||
                        snapshot.powerFeatures?.wheelSpeedDataSupported == true ||
                        snapshot.powerFeatures?.wheelDistanceDataSupported == true
                    )
                )
            knownType != null -> isWheelSpeedSensor(knownType)
            else -> assignedPos == WheelPosition.FRONT || assignedPos == WheelPosition.REAR
        }
    }

    /**
     * Loads multi-period usage statistics for [item] off the Main Thread on [ioDispatcher] and
     * publishes the combined `[item.statsData] + periods` sheet payload to [detailedStatsSheet]
     * (`REQ-UI-2817.1`, `REQ-NFR-018`).
     */
    @Suppress("TooGenericExceptionCaught")
    fun loadDetailedStats(item: EquipmentItem) {
        synchronized(statsLock) {
            statsLoadJob?.cancel()
            val generation = ++statsLoadGeneration
            statsLoadJob = viewModelScope.launch(ioDispatcher) {
                try {
                    val periods = getDetailedStats(item.name, item.id, item.firstUsed)
                    val allStats = listOf(item.statsData) + periods
                    synchronized(statsLock) {
                        if (statsLoadGeneration == generation) {
                            _detailedStatsSheet.value = item.name to allStats
                        }
                    }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    runCatching { Log.e("EquipmentViewModel", "Failed to load detailed stats for ${item.id}", e) }
                }
            }
        }
    }

    /**
     * Dismisses the detailed stats sheet and cancels any in-flight stats load so late results
     * cannot re-open the sheet (`REQ-UI-2817.1`).
     */
    fun dismissDetailedStats() {
        synchronized(statsLock) {
            statsLoadGeneration++
            statsLoadJob?.cancel()
            statsLoadJob = null
            _detailedStatsSheet.value = null
        }
    }

    fun getDetailedStats(equipmentName: String, equipmentId: Long, firstUsageDate: String?): List<StatsData> {
        return StatsPeriodHelper.getDetailedStats(
            context = getApplication(),
            firstUsageDate = firstUsageDate,
            fetchPeriod = { title, startS, endS ->
                val raw = effectiveWorkoutRepo.getEquipmentStatsForPeriod(equipmentId, startS, endS)
                StatsData.fromDatabase(
                    primaryTitle = equipmentName,
                    secondaryTitle = title,
                    stats = raw,
                    equipmentId = equipmentId,
                    startTimeS = startS,
                    endTimeS = endS
                )
            }
        )
    }

    @Suppress("TooGenericExceptionCaught")
    fun updateEquipment(item: EquipmentItem) {
        val trimmedName = item.name.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            try {
                // TODO: when the strava frame type is changed, we should also update strava.
                val (allowedDeviceIds, allowedWheelPositions) = filterLinkableDevices(
                    deviceIds = item.linkedDeviceIds,
                    wheelPositions = item.linkedDeviceWheelPositions
                )

                if (allowedWheelPositions.isNotEmpty()) {
                    effectiveEquipmentRepo.updateEquipment(
                        item.id,
                        trimmedName,
                        item.frameType,
                        allowedDeviceIds,
                        item.isRetired,
                        allowedWheelPositions
                    )
                } else {
                    effectiveEquipmentRepo.updateEquipment(
                        item.id, trimmedName, item.frameType, allowedDeviceIds, item.isRetired
                    )
                }

                // Update Sport Type links
                effectiveEquipmentRepo.updateLinksForEquipment(item.id, item.linkedSportTypeIds)

                loadEquipment() // Refresh the list for the UI
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e("EquipmentViewModel", "Failed to update equipment ${item.id}", e)
            }
        }
    }

    fun toggleRetired(item: EquipmentItem) {
        viewModelScope.launch(ioDispatcher) {
            effectiveEquipmentRepo.setEquipmentRetired(item.id, !item.isRetired)
            loadEquipment()
        }
    }

    fun addEquipment(
        name: String,
        frameType: Int,
        linkedDeviceIds: List<Long>,
        linkedSportTypes: List<Long>,
        linkedDeviceWheelPositions: Map<Long, WheelPosition> = emptyMap()
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            val (allowedDeviceIds, allowedWheelPositions) = filterLinkableDevices(
                deviceIds = linkedDeviceIds,
                wheelPositions = linkedDeviceWheelPositions
            )

            // Add the equipment and get the new ID
            val newEquipmentId = if (allowedWheelPositions.isNotEmpty()) {
                effectiveEquipmentRepo.addEquipment(trimmedName, frameType, allowedDeviceIds, allowedWheelPositions)
            } else {
                effectiveEquipmentRepo.addEquipment(trimmedName, frameType, allowedDeviceIds)
            }

            // If the insertion was successful, update the link table
            if (newEquipmentId != -1L) {
                effectiveEquipmentRepo.updateLinksForEquipment(newEquipmentId, linkedSportTypes)
            }

            loadEquipment() // Refresh the list

            // Evaluate N+1 garage qualification post-save (REQ-SET-088.3)
            if (newEquipmentId != -1L) {
                checkGarageNudge()
            }
        }
    }

    /**
     * Evaluates garage league status after adding new equipment and emits a nudge event if
     * qualified (`REQ-SET-088.3`, `REQ-UI-2817.2`), propagating coroutine cancellation cleanly.
     */
    @Suppress("TooGenericExceptionCaught")
    fun checkGarageNudge() {
        viewModelScope.launch(ioDispatcher) {
            try {
                val event = garageLeagueDetector.evaluateNudge()
                if (event != null) {
                    garageLeagueDetector.markNudgeShown(event.league)
                    _garageNudgeEvent.value = event
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { Log.w("EquipmentViewModel", "Skipping garage nudge evaluation", e) }
            }
        }
    }

    fun dismissGarageNudge() {
        _garageNudgeEvent.value = null
    }

    fun deleteEquipment(item: EquipmentItem) {
        viewModelScope.launch(ioDispatcher) {
            effectiveEquipmentRepo.deleteEquipment(item.id)
            loadEquipment() // Refresh the list
        }
    }
}
