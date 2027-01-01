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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.devices.radar.RadarHardwareThreatFlashPolicy
import com.atrainingtracker.banalservice.devices.radar.RadarLightAtomicSaveLatch
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.setHardwareThreatFlashPolicy
import com.atrainingtracker.banalservice.ui.devices.GetMergedDevicesUseCase
import com.atrainingtracker.banalservice.ui.devices.devicedata.BikePowerFeatures
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicedata.PowerFeatureDisplay
import com.atrainingtracker.banalservice.ui.devices.devicedata.isWheelSpeedSensor
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.PowerMeterControlRepository
import com.atrainingtracker.trainingtracker.repositories.PowerMeterCrankLengthOutcome
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Staged in-memory draft toggles for ATT Position & Speed Fusion (`REQ-UI-2799.2`, `REQ-FIL-066.2`,
 * `ATT-8125`, `ATT-9861`). Persisted atomically to [AttFusedPreferences] strictly on Save.
 */
data class AttFusedDraftConfig(
    val positionFusionEnabled: Boolean = true,
    val gnssEnabled: Boolean = true,
    val wheelEnabled: Boolean = true,
    val gyroEnabled: Boolean = true,
    val autoCalibEnabled: Boolean = false
)

/**
 * Staged in-memory draft toggles for ATT Altitude & Slope Fusion (`REQ-UI-2799.2`, `REQ-FIL-066.2`,
 * `ATT-8125`, `ATT-9861`). Persisted atomically via [AttFusedPreferences.saveUnifiedConfig] on Save.
 */
data class AttFusedAltitudeDraftConfig(
    val altitudeFusionEnabled: Boolean = true,
    val barometerEnabled: Boolean = true,
    val demEnabled: Boolean = false,
    val gpsEnabled: Boolean = false,
    val speedEnabled: Boolean = true
)

/**
 * Staged in-memory draft radar tail light selection (`REQ-UI-2799.2`, `ATT-8125`).
 * Applied to [RadarLightController] strictly on Save and discarded on Cancel.
 */
data class RadarLightDraftSelection(
    val isAutoMode: Boolean,
    val mode: RadarLightMode
)

/**
 * Staged in-memory draft toggles for RearVue 820 hardware threat-flash policy (`REQ-CON-077.2`,
 * `REQ-UI-2799.2`, `ATT-10606`). Persisted atomically on Save and discarded on Cancel.
 */
data class RadarHardwareThreatFlashDraft(
    val inOff: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_OFF,
    val inAuto: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_AUTO,
    val inFixed: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_FIXED
)

/**
 * Resolved active shoe vs. sensor fallback calibration scope for `DeviceType.RUN_SPEED` in
 * [EditDeviceDialog] (`REQ-SEN-044.3`, `REQ-SEN-044.4`).
 */
data class FootPodScopeUiState(
    val activeShoeId: Long? = null,
    val activeShoeName: String? = null,
    val linkedRunShoeCount: Int = 0
)

/**
 * ViewModel for the EditDeviceDialogFragment
 *
 * It provides the UI with device data and handles user actions like saving.
 * It survives configuration changes and acts as the bridge to the data layer (Repository).
 *
 * @param application The application context, needed to get the repository instance.
 */
class EditDeviceViewModel internal constructor(
    private val application: Application,
    private val devicesRepository: DeviceDataRepository,
    private val banalServiceRepository: BANALServiceRepository,
    private val discoveryManager: EquipmentAndSportTypeDiscoveryManager,
    private val equipmentRepository: EquipmentRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val tuningPreferencesDataStore: TuningPreferencesDataStore? = null,
    private val powerMeterControlRepository: PowerMeterControlRepository? = null
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        devicesRepository = DeviceDataRepository.getInstance(application),
        banalServiceRepository = BANALServiceRepository.getInstance(application),
        discoveryManager = EquipmentAndSportTypeDiscoveryManager.getInstance(application),
        equipmentRepository = EquipmentRepository.getInstance(application),
        ioDispatcher = Dispatchers.IO,
        tuningPreferencesDataStore = runCatching { TuningPreferencesDataStore.getInstance(application) }.getOrNull(),
        powerMeterControlRepository = runCatching { PowerMeterControlRepository.getInstance(application) }.getOrNull()
    )

    private fun resolveTuningDataStore(): TuningPreferencesDataStore? = tuningPreferencesDataStore

    private val useCase = GetMergedDevicesUseCase(
        devicesRepository,
        banalServiceRepository,
        application
    )

    // The ID of the device currently being edited.
    private val _editingId = MutableStateFlow<Long?>(null)

    // The device data with the data of its sensors.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val deviceLiveData: Flow<DeviceUiData?> = _editingId
        .flatMapLatest { id ->
            if (id == null) flowOf(null)
            else useCase.getMergedDeviceById(id)
        }

    // The single source of truth for the UI. This holds the CURRENT state of the device being edited.
    private val _deviceSnapshot = MutableStateFlow<DeviceUiData?>(null)
    val deviceSnapshot: StateFlow<DeviceUiData?> = _deviceSnapshot.asStateFlow()

    // Stable persisted pre-edit device identity used for Polar capability evaluation (REQ-CON-049.4)
    private val _persistedDeviceIdentity = MutableStateFlow<DeviceUiData?>(null)
    val persistedDeviceIdentity: StateFlow<DeviceUiData?> = _persistedDeviceIdentity.asStateFlow()

    // Longitudinal wheel circumference history scoped to this sensor's linked bikes & positions (REQ-SEN-033.2)
    private val _wheelCircumferenceHistory = MutableStateFlow<List<WheelCircumferenceRecord>>(emptyList())
    val wheelCircumferenceHistory: StateFlow<List<WheelCircumferenceRecord>> = _wheelCircumferenceHistory.asStateFlow()

    // Longitudinal foot pod calibration history & active shoe scope (REQ-SEN-044.3, REQ-SEN-044.5)
    private val _footPodCalibrationHistory = MutableStateFlow<List<FootPodCalibrationRecord>>(emptyList())
    val footPodCalibrationHistory: StateFlow<List<FootPodCalibrationRecord>> = _footPodCalibrationHistory.asStateFlow()

    private val _footPodScope = MutableStateFlow(FootPodScopeUiState())
    val footPodScope: StateFlow<FootPodScopeUiState> = _footPodScope.asStateFlow()

    // Live ANT+/BLE power-meter calibration & crank-length control state (REQ-CON-083.3, REQ-UI-2813.1)
    private val _powerMeterControlState = MutableStateFlow<PowerMeterControlSnapshot?>(null)
    val powerMeterControlState: StateFlow<PowerMeterControlSnapshot?> = _powerMeterControlState.asStateFlow()

    // Indicates if the device could not be found/loaded from the database
    private val _deviceNotFound = MutableStateFlow(false)
    val deviceNotFound: StateFlow<Boolean> = _deviceNotFound.asStateFlow()

    // Draft-only staged preferences & radar mode persisted strictly on Save (REQ-UI-2799.2, ATT-8125)
    private val _attFusedDraft = MutableStateFlow<AttFusedDraftConfig?>(null)
    val attFusedDraft: StateFlow<AttFusedDraftConfig?> = _attFusedDraft.asStateFlow()

    private val _attFusedAltitudeDraft = MutableStateFlow<AttFusedAltitudeDraftConfig?>(null)
    val attFusedAltitudeDraft: StateFlow<AttFusedAltitudeDraftConfig?> = _attFusedAltitudeDraft.asStateFlow()

    private val _radarLightDraft = MutableStateFlow<RadarLightDraftSelection?>(null)
    val radarLightDraft: StateFlow<RadarLightDraftSelection?> = _radarLightDraft.asStateFlow()

    private val _radarThreatFlashPersisted = MutableStateFlow(RadarHardwareThreatFlashDraft())
    val radarThreatFlashPersisted: StateFlow<RadarHardwareThreatFlashDraft> = _radarThreatFlashPersisted.asStateFlow()

    private val _radarThreatFlashDraft = MutableStateFlow<RadarHardwareThreatFlashDraft?>(null)
    val radarThreatFlashDraft: StateFlow<RadarHardwareThreatFlashDraft?> = _radarThreatFlashDraft.asStateFlow()

    // Persisted & draft-staged Post-Workout ERTS smoothing preference for Fused sensors (REQ-FIL-017.5, REQ-UI-2799.2, ATT-8113)
    private val _postWorkoutErtsPersisted = MutableStateFlow(
        TuningPreferencesDefaults.DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED
    )
    val postWorkoutErtsPersisted: StateFlow<Boolean> = _postWorkoutErtsPersisted.asStateFlow()

    private val _postWorkoutErtsDraft = MutableStateFlow<Boolean?>(null)
    val postWorkoutErtsDraft: StateFlow<Boolean?> = _postWorkoutErtsDraft.asStateFlow()

    private var ertsObserverJob: Job? = null
    private var radarThreatFlashObserverJob: Job? = null
    private var historyLoadJob: Job? = null
    private var historyObserverJob: Job? = null
    private var baselineObserverJob: Job? = null
    private var footPodLoadJob: Job? = null
    private var footPodObserverJob: Job? = null
    private var powerMeterObserverJob: Job? = null
    private var powerMeterCommandJob: Job? = null

    private fun cancelObservers() {
        ertsObserverJob?.cancel(); ertsObserverJob = null
        radarThreatFlashObserverJob?.cancel(); radarThreatFlashObserverJob = null
        historyLoadJob?.cancel(); historyLoadJob = null
        historyObserverJob?.cancel(); historyObserverJob = null
        baselineObserverJob?.cancel(); baselineObserverJob = null
        footPodLoadJob?.cancel(); footPodLoadJob = null
        footPodObserverJob?.cancel(); footPodObserverJob = null
        powerMeterObserverJob?.cancel(); powerMeterObserverJob = null
        powerMeterCommandJob?.cancel(); powerMeterCommandJob = null
    }

    private var hasUnsavedChanges: Boolean = false
    private var hasPendingBaselineReset: Boolean = false
    private var pendingBaselineResetCircumferenceMm: Int? = null
    private var footPodFactorEdited: Boolean = false
    private var footPodManualResetPending: Boolean = false
    @Volatile private var persistedRunSpeedFallbackFactor: Double = 1.0

    /**
     * Loads the initial device data from the repository and populates the initial UI state.
     * Preserves dirty unsaved draft edits across configuration changes (rotation) for the same
     * [deviceId] while still reloading fresh persisted snapshots when clean or reopened
     * (`REQ-UI-2799.2`, `TST-UI-216.3`).
     */
    fun loadInitialDeviceData(deviceId: Long) {
        if (_editingId.value == deviceId && _deviceSnapshot.value != null && hasUnsavedChanges) {
            return
        }
        cancelObservers()
        hasUnsavedChanges = false
        hasPendingBaselineReset = false
        pendingBaselineResetCircumferenceMm = null
        footPodFactorEdited = false
        footPodManualResetPending = false
        persistedRunSpeedFallbackFactor = 1.0
        _attFusedDraft.value = null; _attFusedAltitudeDraft.value = null; _radarLightDraft.value = null
        _radarThreatFlashDraft.value = null; _radarThreatFlashPersisted.value = RadarHardwareThreatFlashDraft()
        _postWorkoutErtsDraft.value = null
        _postWorkoutErtsPersisted.value = TuningPreferencesDefaults.DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED
        _wheelCircumferenceHistory.value = emptyList(); _footPodCalibrationHistory.value = emptyList()
        _footPodScope.value = FootPodScopeUiState()
        _powerMeterControlState.value = null
        val snapshot = devicesRepository.getDeviceSnapshotById(deviceId)
        if (snapshot == null) {
            _editingId.value = null
            _deviceSnapshot.value = null
            _persistedDeviceIdentity.value = null
            _deviceNotFound.value = true
        } else {
            _deviceNotFound.value = false
            _persistedDeviceIdentity.value = snapshot
            _deviceSnapshot.value = snapshot
            _editingId.value = deviceId
            initializeDeviceSpecificState(deviceId, snapshot)
        }
    }

    private fun initializeDeviceSpecificState(deviceId: Long, snapshot: DeviceUiData) {
        if (snapshot.deviceType.canonical() == DeviceType.ATT_FUSED) {
            _attFusedDraft.value = runCatching {
                AttFusedDraftConfig(
                    AttFusedPreferences.isPositionFusionEnabled(application),
                    AttFusedPreferences.isGnssEnabled(application),
                    AttFusedPreferences.isWheelEnabled(application),
                    AttFusedPreferences.isGyroEnabled(application),
                    AttFusedPreferences.isAutoCalibEnabled(application)
                )
            }.getOrElse { AttFusedDraftConfig() }
            _attFusedAltitudeDraft.value = runCatching {
                AttFusedAltitudeDraftConfig(
                    AttFusedAltitudePreferences.isAltitudeFusionEnabled(application),
                    AttFusedAltitudePreferences.isBarometerEnabled(application),
                    AttFusedAltitudePreferences.isDemEnabled(application),
                    AttFusedAltitudePreferences.isGpsEnabled(application),
                    AttFusedAltitudePreferences.isSpeedEnabled(application)
                )
            }.getOrElse { AttFusedAltitudeDraftConfig() }
        }
        if (shouldShowPostWorkoutErtsToggle(snapshot.deviceType)) observePostWorkoutErts(deviceId)
        if (snapshot.deviceType == DeviceType.BIKE_RADAR) observeRadarThreatFlashPolicy(deviceId)
        if (snapshot.protocol == Protocol.BLUETOOTH_LE && snapshot.deviceType == DeviceType.HRM) {
            runCatching { devicesRepository.backfillLegacyPolarIdentityIfNeeded(snapshot) }
        }
        if (supportsWheelCircumference(snapshot)) loadWheelCircumferenceHistory(deviceId)
        if (snapshot.deviceType == DeviceType.RUN_SPEED) {
            persistedRunSpeedFallbackFactor = snapshot.calibrationFactor ?: 1.0
            loadFootPodCalibrationState(deviceId, snapshot.linkedEquipment)
        }
        if (snapshot.deviceType == DeviceType.BIKE_POWER) {
            observePowerMeterControl(deviceId)
        }
    }

    private fun observePowerMeterControl(deviceId: Long) {
        val repo = powerMeterControlRepository ?: return
        _powerMeterControlState.value = repo.getSnapshot(deviceId)
        powerMeterObserverJob = viewModelScope.launch {
            runCatching {
                repo.observeDevice(deviceId).collect { snap ->
                    if (_editingId.value == deviceId) _powerMeterControlState.value = snap
                }
            }
        }
    }

    /** Triggers manual zero-offset calibration for the currently edited `BIKE_POWER` sensor (`REQ-UI-2813.1`). */
    fun calibratePowerMeter() {
        val id = _editingId.value ?: return
        val repo = powerMeterControlRepository ?: return
        powerMeterCommandJob?.cancel()
        powerMeterCommandJob = viewModelScope.launch {
            repo.requestManualZeroOffset(id)
        }
    }

    /**
     * Transmits [crankLengthMm] to the connected `BIKE_POWER` sensor and persists strictly on hardware
     * `SUCCESS` via [PowerMeterControlRepository.applyCrankLength], syncing `_deviceSnapshot` without
     * flipping `hasUnsavedChanges` so tapping Save never reverts it (`REQ-UI-2813.1`, `REQ-UI-2799.2`).
     */
    fun applyPowerMeterCrankLength(crankLengthMm: Double) {
        val id = _editingId.value ?: return
        val repo = powerMeterControlRepository ?: return
        powerMeterCommandJob?.cancel()
        powerMeterCommandJob = viewModelScope.launch {
            val outcome = repo.applyCrankLength(id, crankLengthMm)
            if (outcome is PowerMeterCrankLengthOutcome.Success && _editingId.value == id) {
                _deviceSnapshot.update { it?.copy(crankLengthMm = outcome.crankLengthMm) }
            }
        }
    }

    private fun observePostWorkoutErts(deviceId: Long) {
        val dataStore = resolveTuningDataStore()
        _postWorkoutErtsPersisted.value = dataStore?.getTuningConfig()?.postWorkoutErtsSmoothingEnabled
            ?: TuningPreferencesDefaults.DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED
        if (dataStore != null) {
            ertsObserverJob = viewModelScope.launch {
                runCatching {
                    dataStore.postWorkoutErtsSmoothingFlow.collect { persisted ->
                        if (_editingId.value == deviceId) _postWorkoutErtsPersisted.value = persisted
                    }
                }
            }
        }
    }

    private fun observeRadarThreatFlashPolicy(deviceId: Long) {
        val dataStore = resolveTuningDataStore()
        _radarThreatFlashPersisted.value = dataStore?.getTuningConfig()?.let {
            RadarHardwareThreatFlashDraft(
                it.radarHardwareThreatFlashInOff, it.radarHardwareThreatFlashInAuto,
                it.radarHardwareThreatFlashInFixed
            )
        } ?: RadarHardwareThreatFlashDraft()
        if (dataStore != null) {
            radarThreatFlashObserverJob = viewModelScope.launch {
                runCatching {
                    dataStore.tuningConfigFlow.collect { cfg ->
                        if (_editingId.value == deviceId) {
                            _radarThreatFlashPersisted.value = RadarHardwareThreatFlashDraft(
                                cfg.radarHardwareThreatFlashInOff, cfg.radarHardwareThreatFlashInAuto,
                                cfg.radarHardwareThreatFlashInFixed
                            )
                        }
                    }
                }
            }
        }
    }

    private fun supportsWheelCircumference(data: DeviceUiData): Boolean {
        return isWheelSpeedSensor(data.deviceType) ||
            (data.deviceType == DeviceType.BIKE_POWER && (
                data.powerFeatures?.wheelRevolutionDataSupported == true ||
                    data.powerFeatures?.wheelSpeedDataSupported == true ||
                    data.powerFeatures?.wheelDistanceDataSupported == true
                ))
    }

    private fun loadWheelCircumferenceHistory(deviceId: Long) {
        historyLoadJob?.cancel()
        historyLoadJob = viewModelScope.launch {
            val history = withContext(ioDispatcher) {
                equipmentRepository.getCircumferenceHistoryForDevice(deviceId)
            }
            if (_editingId.value == deviceId) {
                _wheelCircumferenceHistory.value = history
            }
        }
        historyObserverJob?.cancel()
        historyObserverJob = viewModelScope.launch {
            EquipmentRepository.circumferenceHistoryChanged.collectLatest {
                val refreshed = withContext(ioDispatcher) {
                    equipmentRepository.getCircumferenceHistoryForDevice(deviceId)
                }
                if (_editingId.value == deviceId) {
                    _wheelCircumferenceHistory.value = refreshed
                }
            }
        }
        baselineObserverJob?.cancel()
        baselineObserverJob = viewModelScope.launch {
            DeviceDataRepository.baselineCircumferenceChanged.collect { changedDeviceId ->
                if (changedDeviceId == deviceId && _editingId.value == deviceId && !hasPendingBaselineReset) {
                    val freshBaseline = devicesRepository.getDeviceSnapshotById(deviceId)?.baselineCircumference
                    if (freshBaseline != null) {
                        _deviceSnapshot.update { current ->
                            if (current != null && current.id == deviceId && !hasPendingBaselineReset) {
                                current.copy(baselineCircumference = freshBaseline)
                            } else {
                                current
                            }
                        }
                    }
                }
            }
        }
    }

    private fun loadFootPodCalibrationState(deviceId: Long, linkedNames: List<String>) {
        footPodLoadJob?.cancel()
        footPodLoadJob = viewModelScope.launch {
            refreshFootPodCalibrationForDraftLinks(deviceId, linkedNames)
        }
        footPodObserverJob?.cancel()
        footPodObserverJob = viewModelScope.launch {
            EquipmentRepository.footPodCalibrationHistoryChanged.collectLatest {
                val links = _deviceSnapshot.value?.linkedEquipment ?: linkedNames
                refreshFootPodCalibrationForDraftLinks(deviceId, links)
            }
        }
    }

    private suspend fun refreshFootPodCalibrationForDraftLinks(deviceId: Long, linkedNames: List<String>) {
        val (scope, resolvedFactor, history) = withContext(ioDispatcher) {
            val activeShoes = runCatching {
                equipmentRepository.getEquipmentItems(com.atrainingtracker.banalservice.BSportType.RUN)
            }.getOrDefault(emptyList()).filter { !it.isRetired && it.name in linkedNames }
            val unique = activeShoes.singleOrNull()
            val s = FootPodScopeUiState(unique?.id, unique?.name, activeShoes.size)
            val fallbackHistory = equipmentRepository.getFootPodFallbackHistoryForDevice(deviceId)
            val freshFallback = fallbackHistory.lastOrNull()?.calibrationFactor ?: persistedRunSpeedFallbackFactor
            persistedRunSpeedFallbackFactor = freshFallback
            val f = unique?.let {
                equipmentRepository.getFootPodShoeCalibrationFactor(deviceId, it.id)?.calibrationFactor
            } ?: freshFallback
            val h = if (unique != null) {
                equipmentRepository.getFootPodCalibrationHistoryForEquipment(unique.id)
            } else {
                fallbackHistory
            }
            Triple(s, f, h)
        }
        if (_editingId.value == deviceId) {
            _footPodScope.value = scope
            _footPodCalibrationHistory.value = history
            if (!footPodFactorEdited) _deviceSnapshot.update { it?.copy(calibrationFactor = resolvedFactor) }
        }
    }

    //--- dealing with wheel sizes
    val wheelSizeNames: List<String> by lazy {
        application.resources.getStringArray(R.array.wheel_size_names).toList()
    }
    // The corresponding integer values in millimeters (e.g., "2105")
    val wheelSizeValues: List<String> by lazy {
        application.resources.getStringArray(R.array.wheel_size_values).toList()
    }

    /**
     * Finds the index of a given circumference value in our master list.
     * @param circumference The circumference in mm (e.g., 2105).
     * @return The index in the list, or 0 if not found.
     */
    @Deprecated("Probably, we don't need this")
    fun getWheelSizePosition(circumference: Int?): Int {
        if (circumference == null) return 0
        val index = wheelSizeValues.indexOf(circumference.toString())
        return if (index != -1) index else 0
    }

    /**
     * Gets the circumference value in mm for a given spinner position.
     * @param position The selected index from the spinner.
     * @return The circumference as an Int, or null if invalid.
     */
    fun getWheelCircumferenceForPosition(position: Int): Int? {
        return wheelSizeValues.getOrNull(position)?.toIntOrNull()
    }


    /**
     * Converts a BikePowerFeatures object into a human-readable list of display-ready items,
     * including a flag to de-emphasize less common features. This keeps the conversion     * logic centralized in the repository.
     *
     * @param features The BikePowerFeatures object from the device data.
     * @return A list of [PowerFeatureDisplay] objects representing the supported features.
     */
    fun getPowerFeaturesForDisplay(features: BikePowerFeatures?): List<PowerFeatureDisplay> {
        if (features == null) {
            return emptyList()
        }

        val displayList = mutableListOf<PowerFeatureDisplay>()

        // --- Always add the default mandatory feature, not deemphasized ---
        displayList.add(
            PowerFeatureDisplay(
                application.getString(R.string.bike_power__instantaneous_power),
                false
            )
        )

        if (features.torqueDataSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__torque_data),
                    false
                )
            )
        }

        if (features.wheelRevolutionDataSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__wheel_revolution_data),
                    false
                )
            )
        }

        if (features.wheelSpeedDataSupported && features.wheelDistanceDataSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__wheel_speed_and_distance_data),
                    false
                )
            )
        } else if (features.wheelSpeedDataSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__wheel_speed_data),
                    false
                )
            )
        } else if (features.wheelDistanceDataSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__wheel_distance_data),
                    false
                )
            )
        }

        if (features.crankRevolutionDataSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__crank_revolution_data),
                    false
                )
            )
        }

        if (features.pedalPowerBalanceSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__pedal_power_balance),
                    false
                )
            )
        }

        if (features.extremaMagnitudesSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__extreme_magnitudes),
                    true
                )
            )
        }

        if (features.extremaAnglesSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__extreme_angles),
                    true
                )
            )
        }

        if (features.deadSpotAnglesSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__top_and_bottom_dead_sport_angles),
                    true
                )
            )
        }

        if (features.pedalSmoothnessSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__pedal_smoothness),
                    false
                )
            )
        }

        if (features.torqueEffectivenessSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__torque_effectiveness),
                    false
                )
            )
        }

        if (features.accumulatedTorqueSupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__accumulated_torque),
                    true
                )
            )
        }

        if (features.accumulatedEnergySupported) {
            displayList.add(
                PowerFeatureDisplay(
                    application.getString(R.string.bike_power__accumulated_energy),
                    true
                )
            )
        }

        return displayList
    }

    // --- Event Handlers from the UI ---


    // called from edit device dialog fragment
    // -> update repository only onSave
    fun onDeviceNameChanged(newName: String) {
        updateState { it.copy(deviceName = newName) }
    }

    /**
     * Updates the in-memory draft equipment links and per-bike [WheelPosition] assignments
     * without mutating SQLite until [saveChanges] is called (`REQ-SEN-031.2`).
     */
    fun onEquipmentChanged(
        newEquipment: List<String>,
        newWheelPositions: Map<String, WheelPosition> = _deviceSnapshot.value?.linkedWheelPositions.orEmpty()
    ) {
        updateState { current ->
            if (!DeviceDataRepository.supportsEquipmentLinking(current.protocol, current.deviceType)) {
                return@updateState current.copy(
                    linkedEquipment = emptyList(),
                    linkedWheelPositions = emptyMap(),
                    linkedSportTypes = emptyList()
                )
            }
            val prunedPositions = if (isWheelSpeedSensor(current.deviceType)) {
                newEquipment.associateWith { eqName ->
                    newWheelPositions[eqName] ?: current.linkedWheelPositions[eqName] ?: WheelPosition.UNSPECIFIED
                }
            } else {
                emptyMap()
            }
            current.copy(
                linkedEquipment = newEquipment,
                linkedWheelPositions = prunedPositions,
                linkedSportTypes = discoveryManager.getSportNamesForEquipmentList(newEquipment)
            )
        }
        val currentSnapshot = _deviceSnapshot.value
        if (currentSnapshot?.deviceType == DeviceType.RUN_SPEED) {
            val deviceId = currentSnapshot.id
            footPodLoadJob?.cancel()
            footPodLoadJob = viewModelScope.launch {
                refreshFootPodCalibrationForDraftLinks(deviceId, newEquipment)
            }
        }
    }


    fun onCalibrationFactorChanged(calibrationValue: Double) {
        footPodFactorEdited = true; footPodManualResetPending = false
        updateState { it.copy(calibrationFactor = calibrationValue) }
    }
    fun onFootPodAutoCalibrateChanged(enabled: Boolean) { updateState { it.copy(footPodAutoCalibrate = enabled) } }
    fun resetFootPodCalibrationFactor() {
        footPodFactorEdited = true; footPodManualResetPending = true
        updateState { it.copy(calibrationFactor = 1.0) }
    }

    fun onWheelCircumferenceChanged(wheelCircumference: Int) {
        updateState { it.copy(wheelCircumference = wheelCircumference) }
    }

    /**
     * Stages a per-device BLE pedal power balance correction toggle (`AUTO_CORRECTED_ONE_PERCENT`
     * <-> `USER_OPTED_OUT_HALF_PERCENT`) in draft state without writing to `Devices.db` or
     * broadcasting until [saveChanges] is called (`REQ-CON-084.5`, `REQ-UI-2799.2`).
     */
    fun onPowerBalanceScaleModeChanged(mode: BlePowerBalanceScaleMode) {
        updateState { current ->
            val currentFeatures = current.powerFeatures ?: return@updateState current
            current.copy(powerFeatures = currentFeatures.copy(powerBalanceScaleMode = mode))
        }
    }

    fun onPolarH10OfflineRecordingChanged(enabled: Boolean) {
        updateState { it.copy(polarH10OfflineRecording = enabled) }
    }

    /**
     * Updates the draft opt-in state for Polar live IMU streaming (`REQ-SET-112.1`, `ATT-8016`).
     */
    fun onPolarLiveImuEnabledChanged(enabled: Boolean) {
        updateState { it.copy(polarLiveImuEnabled = enabled) }
    }

    /**
     * Updates the draft opt-in state for Polar Verity Sense optical PPI streaming (`REQ-SET-155.5`, `ATT-10903`).
     */
    fun onPolarPpiEnabledChanged(enabled: Boolean) {
        updateState { it.copy(polarPpiEnabled = enabled) }
    }

    /**
     * Stages a draft toggle change for ATT Odometry Fusion without writing to [AttFusedPreferences]
     * until [saveChanges] is invoked (`REQ-UI-2799.2`, `ATT-8125`).
     */
    fun onAttFusedConfigChanged(update: (AttFusedDraftConfig) -> AttFusedDraftConfig) {
        hasUnsavedChanges = true
        _attFusedDraft.update { current -> update(current ?: AttFusedDraftConfig()) }
    }

    /**
     * Stages a draft toggle change for ATT Altitude & Slope Fusion without writing to
     * [AttFusedAltitudePreferences] until [saveChanges] is invoked (`REQ-UI-2799.2`, `ATT-8125`).
     */
    fun onAttFusedAltitudeConfigChanged(update: (AttFusedAltitudeDraftConfig) -> AttFusedAltitudeDraftConfig) {
        hasUnsavedChanges = true
        _attFusedAltitudeDraft.update { current -> update(current ?: AttFusedAltitudeDraftConfig()) }
    }

    /**
     * Stages a draft toggle change for Post-Workout ERTS smoothing without writing to
     * [TuningPreferencesDataStore] until [saveChanges] is invoked (`REQ-FIL-017.5`, `REQ-UI-2799.2`, `ATT-8113`).
     */
    fun onPostWorkoutErtsSmoothingChanged(enabled: Boolean) {
        hasUnsavedChanges = true
        _postWorkoutErtsDraft.value = enabled
    }

    /**
     * Stages a draft radar tail light selection inside EditDeviceDialog without mutating
     * [RadarLightController] or `TuningPreferencesDataStore` until [saveChanges] is invoked
     * (`REQ-UI-2799.2`, `ATT-8125`).
     */
    fun onRadarLightSelectionChanged(isAutoMode: Boolean, mode: RadarLightMode) {
        hasUnsavedChanges = true
        _radarLightDraft.value = RadarLightDraftSelection(isAutoMode = isAutoMode, mode = mode)
    }

    /** Stages a RearVue 820 hardware threat-flash toggle without persisting until [saveChanges]. */
    fun onRadarThreatFlashPolicyChanged(update: (RadarHardwareThreatFlashDraft) -> RadarHardwareThreatFlashDraft) {
        hasUnsavedChanges = true
        _radarThreatFlashDraft.update { current -> update(current ?: _radarThreatFlashPersisted.value) }
    }

    /**
     * Stages a silent-learning tire pressure baseline reset (`BASELINE_PENDING_RECALIBRATION = -1.0`)
     * in draft state without writing to `Devices.db` until [saveChanges] is called
     * (`REQ-SEN-036.4`, `REQ-UI-2799.2`, `ATT-9948`).
     */
    fun resetTirePressureBaseline() {
        if (_editingId.value == null && deviceSnapshot.value == null) return
        val currentCircumference = deviceSnapshot.value?.wheelCircumference
        pendingBaselineResetCircumferenceMm = currentCircumference
        hasPendingBaselineReset = true
        updateState {
            it.copy(baselineCircumference = DeviceDataRepository.BASELINE_PENDING_RECALIBRATION)
        }
    }

    /**
     * Discards all staged in-memory draft changes without writing to SQLite, SharedPreferences,
     * or DataStore (`REQ-UI-2799.2`, `ATT-8125`). Called on dialog Cancel / dismiss so reopening
     * the same device reloads fresh persisted values.
     */
    fun discardDraft() {
        cancelObservers()
        hasUnsavedChanges = false; hasPendingBaselineReset = false; pendingBaselineResetCircumferenceMm = null
        footPodFactorEdited = false; footPodManualResetPending = false
        _attFusedDraft.value = null; _attFusedAltitudeDraft.value = null; _radarLightDraft.value = null
        _radarThreatFlashDraft.value = null; _radarThreatFlashPersisted.value = RadarHardwareThreatFlashDraft()
        _postWorkoutErtsDraft.value = null
        _postWorkoutErtsPersisted.value = TuningPreferencesDefaults.DEFAULT_POST_WORKOUT_ERTS_SMOOTHING_ENABLED
        _editingId.value = null; _deviceSnapshot.value = null; _persistedDeviceIdentity.value = null
        _wheelCircumferenceHistory.value = emptyList(); _footPodCalibrationHistory.value = emptyList()
        _footPodScope.value = FootPodScopeUiState()
        _powerMeterControlState.value = null; _deviceNotFound.value = false
    }

    /**
     * A generic helper function to safely update the state.
     * It ensures we always work with a non-null state and posts the result.
     */
    private fun updateState(updateAction: (currentState: DeviceUiData) -> DeviceUiData) {
        _deviceSnapshot.update { currentState ->
            if (currentState != null) {
                hasUnsavedChanges = true
                updateAction(currentState)
            } else {
                null
            }
        }
    }

    /**
     * Persists all staged device, preference, TPMS baseline, and radar draft edits permanently
     * (`REQ-UI-2799.2`, `ATT-8125`).
     */
    fun saveChanges() {
        val finalState = _deviceSnapshot.value ?: return
        val id = _editingId.value ?: finalState.id
        cancelObservers()
        val fusedDraft = _attFusedDraft.value
        val fusedAltDraft = _attFusedAltitudeDraft.value
        val radarDraft = _radarLightDraft.value
        val threatFlashDraft = _radarThreatFlashDraft.value
        val ertsDraft = _postWorkoutErtsDraft.value
        val shouldResetBaseline = hasPendingBaselineReset
        val baselineCircumferenceMm = finalState.wheelCircumference ?: pendingBaselineResetCircumferenceMm
        val isRunSpeed = finalState.deviceType == DeviceType.RUN_SPEED
        val shouldPersistFootPodFactor = isRunSpeed && footPodFactorEdited
        val isFootPodManualReset = footPodManualResetPending
        val stagedFootPodFactor = finalState.calibrationFactor ?: 1.0
        hasUnsavedChanges = false; hasPendingBaselineReset = false; pendingBaselineResetCircumferenceMm = null
        footPodFactorEdited = false; footPodManualResetPending = false
        _radarLightDraft.value = null; _radarThreatFlashDraft.value = null; _postWorkoutErtsDraft.value = null

        val isAttFused = finalState.deviceType.canonical() == DeviceType.ATT_FUSED
        if (isAttFused && (fusedDraft != null || fusedAltDraft != null)) {
            AttFusedPreferences.saveUnifiedConfig(
                context = application,
                position = fusedDraft?.let {
                    AttFusedPreferences.PositionConfig(
                        it.positionFusionEnabled, it.gnssEnabled, it.wheelEnabled,
                        it.gyroEnabled, it.autoCalibEnabled
                    )
                },
                altitude = fusedAltDraft?.let {
                    AttFusedPreferences.AltitudeConfig(
                        it.altitudeFusionEnabled, it.barometerEnabled, it.demEnabled,
                        it.gpsEnabled, it.speedEnabled
                    )
                }
            )
        }
        val isBikeRadar = finalState.deviceType == DeviceType.BIKE_RADAR
        val hasRadarUpdates = isBikeRadar && (radarDraft != null || threatFlashDraft != null)
        val radarDataStore = if (hasRadarUpdates) resolveTuningDataStore() else null
        var atomicRadarGens: Pair<Long, Long>? = null
        if (hasRadarUpdates) {
            val policyToApply = threatFlashDraft?.let {
                RadarHardwareThreatFlashPolicy(it.inOff, it.inAuto, it.inFixed)
            }
            if (radarDataStore != null) {
                atomicRadarGens = RadarLightAtomicSaveLatch.begin(radarDraft?.isAutoMode, policyToApply)
            }
            if (threatFlashDraft != null) {
                _radarThreatFlashPersisted.value = threatFlashDraft
                RadarLightController.setHardwareThreatFlashPolicy(
                    threatFlashDraft.inOff, threatFlashDraft.inAuto, threatFlashDraft.inFixed
                )
            }
            if (radarDraft != null) {
                val persistIndividually = (radarDataStore == null)
                if (radarDraft.isAutoMode) RadarLightController.setAutoMode(persist = persistIndividually)
                else RadarLightController.setManualLightMode(radarDraft.mode, persist = persistIndividually)
            }
        }
        val persistedErtsUpdate = ertsDraft?.takeIf { shouldShowPostWorkoutErtsToggle(finalState.deviceType) }
        if (persistedErtsUpdate != null) {
            _postWorkoutErtsPersisted.value = persistedErtsUpdate
        }

        val canLinkEquipment = DeviceDataRepository.supportsEquipmentLinking(
            finalState.protocol,
            finalState.deviceType
        )
        val hasStaleLinks = finalState.linkedEquipment.isNotEmpty() ||
            finalState.linkedWheelPositions.isNotEmpty() ||
            finalState.linkedSportTypes.isNotEmpty()
        val persistedFinalState = if (canLinkEquipment || !hasStaleLinks) {
            finalState
        } else {
            finalState.copy(
                linkedEquipment = emptyList(),
                linkedWheelPositions = emptyMap(),
                linkedSportTypes = emptyList()
            )
        }

        viewModelScope.launch {
            if (radarDataStore != null && atomicRadarGens != null) {
                val (selGen, polGen) = atomicRadarGens
                withContext(NonCancellable) {
                    try {
                        radarDataStore.updateRadarLightAndThreatFlashConfig(
                            isAuto = radarDraft?.isAutoMode,
                            mode = radarDraft?.takeIf { !it.isAutoMode }?.mode,
                            inOff = threatFlashDraft?.inOff,
                            inAuto = threatFlashDraft?.inAuto,
                            inFixed = threatFlashDraft?.inFixed
                        )
                    } finally {
                        RadarLightAtomicSaveLatch.finish(selGen, polGen)
                    }
                }
            }
            if (persistedErtsUpdate != null) {
                withContext(NonCancellable) {
                    resolveTuningDataStore()?.updatePostWorkoutErtsSmoothingEnabled(persistedErtsUpdate)
                }
            }
            devicesRepository.updateDevice(persistedFinalState, preserveRunSpeedFallbackFactor = isRunSpeed)
            if (shouldPersistFootPodFactor) {
                val resolvedShoeId = withContext(ioDispatcher) {
                    equipmentRepository.resolveUniqueActiveRunShoeForDevice(id)?.id
                }
                devicesRepository.saveFootPodCalibration(
                    id, resolvedShoeId, stagedFootPodFactor, isFootPodManualReset
                )
            }
            if (isAttFused && (fusedDraft != null || fusedAltDraft != null)) {
                devicesRepository.refreshDeviceFromDb(id)
            }
            if (shouldResetBaseline) {
                devicesRepository.resetTirePressureBaseline(id, baselineCircumferenceMm)
                val refreshedHistory = withContext(ioDispatcher) {
                    equipmentRepository.getCircumferenceHistoryForDevice(id)
                }
                if (_editingId.value == id) _wheelCircumferenceHistory.value = refreshedHistory
            }
        }
    }

    /** Returns the persisted Bluetooth MAC address for [deviceId] via the repository layer. */
    fun getBluetoothMacAddress(deviceId: Long): String? = devicesRepository.getBluetoothMACAddress(deviceId)
}
