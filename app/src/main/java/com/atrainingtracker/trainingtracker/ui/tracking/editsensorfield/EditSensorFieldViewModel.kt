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

package com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield

import android.app.Application
import android.util.Log
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.SensorFilterDefaults
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TelemetryGraphColorPreferences
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.settings.ZoneDisplayOptionsDraft
import com.atrainingtracker.trainingtracker.ui.settings.ZoneProfileTarget
import com.atrainingtracker.trainingtracker.ui.settings.resolveZoneProfileTarget
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingSparklineResolver
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Determines whether a [SensorType] should be included in the available sensor types list
 * based on the active Physiology & Training Models and Running Dynamics display toggles
 * (`REQ-UI-403`, `REQ-SET-152.3`).
 *
 * If [type] matches [initialSensorType], it is always included so that editing an existing
 * field configured with a disabled model's or Running Dynamics sensor does not break.
 */
@Suppress("LongParameterList")
fun shouldIncludeSensorType(
    type: SensorType,
    initialSensorType: SensorType?,
    enableCogganPowerMetrics: Boolean,
    enableCriticalPowerModel: Boolean,
    enableCardioPowerDynamics: Boolean = false,
    showStepLength: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_STEP_LENGTH,
    showVerticalOscillation: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_VERTICAL_OSCILLATION,
    showGroundContactTime: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_GROUND_CONTACT_TIME,
    showVerticalRatio: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_VERTICAL_RATIO,
    showGroundContactBalance: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_GROUND_CONTACT_BALANCE
): Boolean {
    if (type == initialSensorType) return true
    return when (type) {
        SensorType.NORMALIZED_POWER,
        SensorType.INTENSITY_FACTOR,
        SensorType.TSS -> enableCogganPowerMetrics
        SensorType.W_PRIME_BAL -> enableCriticalPowerModel
        SensorType.LIVE_HR_DRIFT -> enableCardioPowerDynamics
        SensorType.STEP_LENGTH -> showStepLength
        SensorType.VERTICAL_OSCILLATION -> showVerticalOscillation
        SensorType.GROUND_CONTACT_TIME -> showGroundContactTime
        SensorType.VERTICAL_RATIO -> showVerticalRatio
        SensorType.GROUND_CONTACT_BALANCE -> showGroundContactBalance
        else -> true
    }
}

/**
 * Intuitive smoothing presets for athletic sensor configurations (ATT-1276, REQ-UI-167, TST-UI-119).
 */
enum class FilterPreset(val labelResId: Int) {
    DIRECT(R.string.filter_preset_direct),
    SMOOTH_3S(R.string.filter_preset_3s),
    SMOOTH_10S(R.string.filter_preset_10s),
    SMOOTH_30S(R.string.filter_preset_30s),
    SESSION_AVG(R.string.filter_preset_avg),
    SESSION_MAX(R.string.filter_preset_max),
    CUSTOM(R.string.filter_preset_custom);

    fun getDisplayName(context: Context): String = context.getString(labelResId)
}

/**
 * Resolves the corresponding quick preset from raw filter configuration parameters.
 */
fun resolveFilterPreset(
    filterType: FilterType,
    constant: Double,
    unit: String
): FilterPreset {
    return when (filterType) {
        FilterType.INSTANTANEOUS -> FilterPreset.DIRECT
        FilterType.AVERAGE -> FilterPreset.SESSION_AVG
        FilterType.MAX_VALUE -> FilterPreset.SESSION_MAX
        FilterType.MOVING_AVERAGE_TIME -> {
            if (unit == "sec") {
                when (constant) {
                    1.0 -> FilterPreset.DIRECT
                    3.0 -> FilterPreset.SMOOTH_3S
                    10.0 -> FilterPreset.SMOOTH_10S
                    30.0 -> FilterPreset.SMOOTH_30S
                    else -> FilterPreset.CUSTOM
                }
            } else {
                FilterPreset.CUSTOM
            }
        }
        FilterType.MOVING_AVERAGE_NUMBER -> FilterPreset.CUSTOM
        FilterType.EXPONENTIAL_SMOOTHING -> FilterPreset.CUSTOM
    }
}

/**
 * Pure helper to determine whether the target cockpit grid row contains multiple fields (REQ-UI-437.3, TST-UI-437.6, ATT-5192).
 *
 * When [isNewField] is true (adding a new field into a row), the resulting row will have multiple fields
 * if there is already at least 1 existing field in that row.
 * When [isNewField] is false (editing an existing field), the row contains multiple fields
 * if there are strictly more than 1 fields currently in that row.
 */
fun calculateIsMultiFieldRow(existingFieldsInTargetRow: Int, isNewField: Boolean): Boolean {
    return if (isNewField) existingFieldsInTargetRow >= 1 else existingFieldsInTargetRow > 1
}

enum class GraphColorScope {
    THIS_TILE,
    ALL_METRIC
}

// This class will hold all the state for our dialog
data class EditDialogUiState(
    val selectedSensorType: SensorType? = null,
    val sportType: BSportType = BSportType.UNKNOWN,
    val availableSensorTypesForCurrentActivityType: List<SensorType> = emptyList(),
    val selectedDeviceId: Long = -1,
    val selectedDeviceName: String? = null,
    val availableDevices: List<Pair<Long, String>> = emptyList(),
    val selectedViewSize: ViewSize = ViewSize.NORMAL,
    val availableViewSizes: List<ViewSize> = ViewSize.values().toList(),
    val showFilterConfigDialog: Boolean = false,
    val filterSummary: String = "",
    val selectedFilterType: FilterType = FilterType.INSTANTANEOUS,
    val filterConstant: Double = 1.0,
    val movingAverageUnit: String = "sec", // "sec", "min", or "samples"
    val isCustomFilterExpanded: Boolean = false,
    val showValue: Boolean = true,
    val showBar: Boolean = false,
    val showGraph: Boolean = false,
    val graphHorizonSeconds: Int = 300,
    val graphColor: String = "GLOBAL_DEFAULT",
    val graphColorScope: GraphColorScope = GraphColorScope.THIS_TILE,
    val colWeight: Float = 1.0f,
    val isMultiFieldRow: Boolean = false,
    val zoneDisplayDraft: ZoneDisplayOptionsDraft = ZoneDisplayOptionsDraft()
) {
    val zoneProfileTarget: ZoneProfileTarget?
        get() = resolveZoneProfileTarget(selectedSensorType, sportType)

    val isBarSupported: Boolean
        get() = TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(selectedSensorType, sportType)

    val isGraphSupported: Boolean
        get() = TrackingViewsDatabaseManager.TrackingViewsDbHelper.isGraphSupported(selectedSensorType)

    val isDynamicZoneSupported: Boolean
        get() = TrackingSparklineResolver.isDynamicZoneSupported(selectedSensorType)

    val activePreset: FilterPreset
        get() = if (isCustomFilterExpanded && resolveFilterPreset(selectedFilterType, filterConstant, movingAverageUnit) != FilterPreset.CUSTOM) {
            FilterPreset.CUSTOM
        } else {
            resolveFilterPreset(selectedFilterType, filterConstant, movingAverageUnit)
        }
}

/**
 * ViewModel managing the editing and creation lifecycle of cockpit sensor field configurations,
 * including sensor type selection, view size, device source selection, and filter smoothing presets.
 *
 * <p>Thread Safety: State mutations execute on Dispatchers.Main via [StateFlow], while persistence
 * operations are dispatched asynchronously via repository coroutines.</p>
 */
class EditSensorFieldViewModel(
    application: Application,
    private val trackingViewsRepository: TrackingViewsRepository,
    private val banalServiceRepository: BANALServiceRepository,
    private val activityType: ActivityType,
    private val sensorFieldId: Long, // use -1L to signal "New Mode
    private val tabViewId: Long,
    private val rowNr: Int,
    private val colNr: Int,          // -1 for new row
    tuningConfigFlow: Flow<TuningConfig> = if (application is TrainingApplication) {
        TuningPreferencesDataStore.getInstance(application).tuningConfigFlow
    } else {
        flowOf(TuningConfig())
    },
    private val settingsDataStore: SettingsDataStore? = if (application is TrainingApplication) {
        SettingsDataStore.getInstance(application)
    } else {
        null
    }
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(EditDialogUiState())
    val uiState: StateFlow<EditDialogUiState> = _uiState.asStateFlow()

    private val dirtyZoneTargets = mutableSetOf<ZoneProfileTarget>()
    private var isApplyAllZoneDisplay = false
    private var hasLocalZoneDisplayEdits = false

    private val activeTuningConfig: StateFlow<TuningConfig> = tuningConfigFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TuningConfig()
    )

    // This flow will ONLY be used to receive updates from the database.
    private val configFromRepoFlow = trackingViewsRepository.getSensorFieldConfig(sensorFieldId).filterNotNull()
    @Volatile
    private var initialConfig: SensorFieldConfig? = null

    private val isNewField = sensorFieldId == -1L

    private fun getFilteredSensorTypes(
        context: Context,
        initialType: SensorType?,
        config: TuningConfig = activeTuningConfig.value
    ): List<SensorType> {
        return ActivityType.getSensorTypeArray(activityType, context).filter { type ->
            shouldIncludeSensorType(
                type = type,
                initialSensorType = initialType,
                enableCogganPowerMetrics = config.enableCogganPowerMetrics,
                enableCriticalPowerModel = config.enableCriticalPowerModel,
                enableCardioPowerDynamics = config.enableCardioPowerDynamics,
                showStepLength = config.showStepLength,
                showVerticalOscillation = config.showVerticalOscillation,
                showGroundContactTime = config.showGroundContactTime,
                showVerticalRatio = config.showVerticalRatio,
                showGroundContactBalance = config.showGroundContactBalance
            )
        }
    }

    init {
        Log.i("EditSensorFieldViewModel", "init(): $sensorFieldId, $tabViewId, $rowNr, $colNr")
        if (isNewField) {
            setupDefaultState()
        } else {
            loadInitialState()
        }
        combine(
            _uiState.map { it.selectedSensorType }.distinctUntilChanged(),
            activeTuningConfig
        ) { _, config ->
            config
        }.onEach { config ->
            val context = getApplication<Application>().applicationContext
            val initialType = initialConfig?.sensorType ?: _uiState.value.selectedSensorType
            _uiState.update { state ->
                state.copy(
                    availableSensorTypesForCurrentActivityType = getFilteredSensorTypes(context, initialType, config)
                )
            }
        }.launchIn(viewModelScope)

        refreshZoneDisplayDraftIfClean()
    }

    /**
     * Re-hydrates [EditDialogUiState.zoneDisplayDraft] from [settingsDataStore] when there are no
     * uncommitted local zone display edits (`REQ-UI-2783.2`).
     */
    fun refreshZoneDisplayDraftIfClean() {
        val dataStore = settingsDataStore ?: return
        viewModelScope.launch {
            val snapshot = dataStore.snapshotFlow.first()
            if (!hasLocalZoneDisplayEdits) {
                _uiState.update { state ->
                    state.copy(zoneDisplayDraft = ZoneDisplayOptionsDraft.fromSnapshot(snapshot))
                }
            }
        }
    }

    /**
     * Discards uncommitted draft edits so a reused VM reflects persisted state (`REQ-STB-040.2`, `REQ-UI-2783.2`).
     */
    fun discardChanges() {
        hasLocalZoneDisplayEdits = false
        dirtyZoneTargets.clear()
        isApplyAllZoneDisplay = false
        refreshZoneDisplayDraftIfClean()
        if (isNewField) {
            setupDefaultState()
        } else {
            val saved = initialConfig
            if (saved != null) viewModelScope.launch { applyConfigToUiState(saved) } else loadInitialState()
        }
    }

    /** Discards uncommitted zone display and tile draft edits (`REQ-UI-2783.2`, `REQ-STB-040.2`). */
    fun discardZoneDisplayChanges() = discardChanges()

    private fun setupDefaultState() {
        val context = getApplication<Application>().applicationContext
        val sportType = activityType.sportType
        // Use a default sensor type (e.g., first available)
        val defaultSensor = SensorType.SPEED_mps
        val defaultFilterConfig = SensorFilterDefaults.getDefaultFilterConfig(defaultSensor)
        val defaultFilterType = defaultFilterConfig.filterType
        val defaultConstant = defaultFilterConfig.filterConstant

        val isBarSupported = TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(defaultSensor, sportType)

        // Create a MOCK initialConfig for the "Add" scenario.
        // This ensures that functions like onFilterConfigDismissed don't crash.
        initialConfig = SensorFieldConfig(
            sensorFieldId = -1,
            rowNr = 0,
            colNr = 0,
            sensorType = defaultSensor,
            sourceDeviceId = -1,
            sourceDeviceName = context.getString(R.string.bestSensor),
            viewSize = ViewSize.NORMAL,
            filterType = defaultFilterType,
            filterConstant = defaultConstant,
            showValue = true,
            showBar = isBarSupported,
            showGraph = false,
            graphHorizonSeconds = 300
        )

        _uiState.update {
            it.copy(
                selectedSensorType = defaultSensor,
                sportType = sportType,
                availableSensorTypesForCurrentActivityType = getFilteredSensorTypes(context, defaultSensor),
                selectedDeviceId = -1,
                selectedDeviceName = context.getString(R.string.bestSensor),
                availableDevices = emptyList(), // Will be updated by side-effect if needed
                selectedViewSize = ViewSize.NORMAL,
                selectedFilterType = defaultFilterType,
                filterConstant = defaultConstant,
                movingAverageUnit = "sec",
                filterSummary = defaultFilterType.getSummary(context, defaultConstant),
                isCustomFilterExpanded = false,
                showValue = true,
                showBar = isBarSupported,
                showGraph = false,
                graphHorizonSeconds = 300,
                graphColor = "GLOBAL_DEFAULT",
                graphColorScope = GraphColorScope.THIS_TILE,
                isMultiFieldRow = false
            )
        }

        if (colNr != -1) {
            viewModelScope.launch {
                val configs = trackingViewsRepository.getSensorFieldConfigsForView(tabViewId).firstOrNull() ?: emptyList()
                val fieldsInRow = configs.filter { it.rowNr == rowNr }
                val isMulti = calculateIsMultiFieldRow(fieldsInRow.size, isNewField = true)
                _uiState.update { it.copy(isMultiFieldRow = isMulti) }
            }
        }
    }

    fun loadInitialState() {
        viewModelScope.launch {
            // Fetch the config just once to populate the dialog initially.
            val loaded = configFromRepoFlow.firstOrNull() ?: return@launch
            initialConfig = loaded
            applyConfigToUiState(loaded)
        }
    }

    private suspend fun applyConfigToUiState(config: SensorFieldConfig) {
        val context = getApplication<Application>().applicationContext

        var initialUnit = "sec"
        var displayConstant = config.filterConstant

        if (config.filterType == FilterType.MOVING_AVERAGE_TIME) {
            if (config.filterConstant >= 60 && config.filterConstant % 60 == 0.0) {
                initialUnit = "min"
                displayConstant = config.filterConstant / 60
            }
        } else if (config.filterType == FilterType.MOVING_AVERAGE_NUMBER) {
            initialUnit = "samples"
        } else if (config.filterType == FilterType.EXPONENTIAL_SMOOTHING) {
            if (displayConstant <= 0.0 || displayConstant > 1.0) {
                displayConstant = 0.8
            }
        }

        val initialPreset = resolveFilterPreset(config.filterType, displayConstant, initialUnit)

        val sportType = activityType.sportType
        val isBarSupported = TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(
            config.sensorType,
            sportType
        )
        val isGraphSupported = TrackingViewsDatabaseManager.TrackingViewsDbHelper.isGraphSupported(config.sensorType)
        val showValue = if (isBarSupported || isGraphSupported) config.showValue else true
        val showBar = if (isBarSupported) config.showBar else false
        val showGraph = if (isGraphSupported) config.showGraph else false
        val graphHorizonSeconds = config.graphHorizonSeconds

        val configs = trackingViewsRepository.getSensorFieldConfigsForView(tabViewId).firstOrNull() ?: emptyList()
        val fieldsInRow = configs.filter { it.rowNr == config.rowNr }
        val isMulti = calculateIsMultiFieldRow(fieldsInRow.size, isNewField = false)

        val devices = getFullDeviceList(config.sensorType)
        _uiState.update { current ->
            EditDialogUiState(
                selectedSensorType = config.sensorType,
                sportType = sportType,
                availableSensorTypesForCurrentActivityType = getFilteredSensorTypes(context, config.sensorType),
                selectedDeviceId = config.sourceDeviceId,
                selectedDeviceName = config.sourceDeviceName,
                availableDevices = devices,
                selectedViewSize = config.viewSize,
                filterSummary = config.filterType.getSummary(context, config.filterConstant),
                selectedFilterType = config.filterType,
                filterConstant = displayConstant,
                movingAverageUnit = initialUnit,
                isCustomFilterExpanded = (initialPreset == FilterPreset.CUSTOM),
                showValue = showValue,
                showBar = showBar,
                showGraph = showGraph,
                graphHorizonSeconds = graphHorizonSeconds,
                graphColor = normalizeGraphColorForSensor(config.sensorType, config.graphColor),
                graphColorScope = GraphColorScope.THIS_TILE,
                colWeight = config.colWeight,
                isMultiFieldRow = isMulti,
                zoneDisplayDraft = current.zoneDisplayDraft
            )
        }
    }

    fun onColWeightChanged(weight: Float) {
        _uiState.update { it.copy(colWeight = if (weight > 0f) weight else 1.0f) }
    }

    fun onSensorTypeChanged(newSensorType: SensorType) {
        viewModelScope.launch {
            val context = getApplication<Application>().applicationContext
            val defaultFilterConfig = SensorFilterDefaults.getDefaultFilterConfig(newSensorType)
            val defaultFilterType = defaultFilterConfig.filterType
            val defaultConstant = defaultFilterConfig.filterConstant
            val isCustom = resolveFilterPreset(defaultFilterType, defaultConstant, defaultFilterConfig.unit) == FilterPreset.CUSTOM
            val sportType = activityType.sportType
            val isBarSupported = TrackingViewsDatabaseManager.TrackingViewsDbHelper.isBarSupported(newSensorType, sportType)

            _uiState.update {
                it.copy(
                    // update the selected sensor type
                    selectedSensorType = newSensorType,
                    sportType = sportType,
                    // but also:
                    // set 'Best' device as source
                    selectedDeviceId = -1,
                    selectedDeviceName = context.getString(R.string.bestSensor),
                    availableDevices = getFullDeviceList(newSensorType),
                    // set filter with smart defaults (e.g., 3s power, 5s pace/slope, 15s VAM, 1s direct for others)
                    filterSummary = defaultFilterType.getSummary(context, defaultConstant),
                    selectedFilterType = defaultFilterType,
                    filterConstant = defaultConstant,
                    movingAverageUnit = defaultFilterConfig.unit,
                    isCustomFilterExpanded = isCustom,
                    showValue = true,
                    showBar = isBarSupported,
                    showGraph = false,
                    graphHorizonSeconds = 300,
                    graphColor = normalizeGraphColorForSensor(newSensorType, it.graphColor)
                )
            }
        }
    }

    fun onShowValueChanged(enabled: Boolean) {
        _uiState.update { state ->
            val otherActive = (state.isBarSupported && state.showBar) || (state.isGraphSupported && state.showGraph)
            if (!enabled && !otherActive) state else state.copy(showValue = enabled)
        }
    }

    fun onShowBarChanged(enabled: Boolean) {
        _uiState.update { state ->
            val otherActive = state.showValue || (state.isGraphSupported && state.showGraph)
            if (!enabled && !otherActive) state else state.copy(showBar = enabled)
        }
    }

    fun onShowGraphChanged(enabled: Boolean) {
        _uiState.update { state ->
            val otherActive = state.showValue || (state.isBarSupported && state.showBar)
            if (!enabled && !otherActive) state else state.copy(showGraph = enabled)
        }
    }

    fun onGraphHorizonChanged(horizonSeconds: Int) {
        _uiState.update { it.copy(graphHorizonSeconds = horizonSeconds) }
    }

    fun onGraphColorChanged(newColor: String) {
        _uiState.update { state ->
            state.copy(graphColor = normalizeGraphColorForSensor(state.selectedSensorType, newColor))
        }
    }

    private fun normalizeGraphColorForSensor(sensorType: SensorType?, graphColor: String): String {
        return if (graphColor == "DYNAMIC_ZONE" && !TrackingSparklineResolver.isDynamicZoneSupported(sensorType)) {
            TrackingViewsDatabaseManager.TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR
        } else {
            graphColor
        }
    }

    fun onGraphColorScopeChanged(newScope: GraphColorScope) {
        _uiState.update { it.copy(graphColorScope = newScope) }
    }

    /**
     * Updates uncommitted [ZoneDisplayOptions] for [target] in the dialog draft until Save (`REQ-UI-2783.2`).
     */
    fun onZoneDisplayOptionsChanged(target: ZoneProfileTarget, updated: ZoneDisplayOptions) {
        hasLocalZoneDisplayEdits = true
        dirtyZoneTargets.add(target)
        _uiState.update { state ->
            state.copy(zoneDisplayDraft = state.zoneDisplayDraft.withUpdated(target, updated))
        }
    }

    /**
     * Copies `showBackground`, `showLeftBar`, `showRightBar`, and `showTextColor` from [sourceTarget]
     * to all 4 zone profiles in the uncommitted draft while preserving `HRV.showGauge` (`REQ-UI-2783.2`).
     */
    fun onApplyZoneDisplayToAll(sourceTarget: ZoneProfileTarget) {
        hasLocalZoneDisplayEdits = true
        isApplyAllZoneDisplay = true
        _uiState.update { state ->
            state.copy(zoneDisplayDraft = state.zoneDisplayDraft.applyToAllFrom(sourceTarget))
        }
    }

    fun onDeviceChanged(newDeviceId: Long, newDeviceName: String) {
        val context = getApplication<Application>().applicationContext

        _uiState.update {
            it.copy(
                selectedDeviceId = newDeviceId,
                selectedDeviceName = newDeviceName
            )
        }
    }

    fun onViewSizeChanged(newViewSize: ViewSize) {
        _uiState.update { it.copy(selectedViewSize = newViewSize) }
    }

    fun onPresetSelected(preset: FilterPreset) {
        val context = getApplication<Application>().applicationContext
        when (preset) {
            FilterPreset.DIRECT -> {
                _uiState.update {
                    it.copy(
                        selectedFilterType = FilterType.INSTANTANEOUS,
                        filterConstant = 1.0,
                        movingAverageUnit = "sec",
                        filterSummary = FilterType.INSTANTANEOUS.getSummary(context, 1.0),
                        isCustomFilterExpanded = false
                    )
                }
            }
            FilterPreset.SMOOTH_3S -> {
                _uiState.update {
                    it.copy(
                        selectedFilterType = FilterType.MOVING_AVERAGE_TIME,
                        filterConstant = 3.0,
                        movingAverageUnit = "sec",
                        filterSummary = FilterType.MOVING_AVERAGE_TIME.getSummary(context, 3.0),
                        isCustomFilterExpanded = false
                    )
                }
            }
            FilterPreset.SMOOTH_10S -> {
                _uiState.update {
                    it.copy(
                        selectedFilterType = FilterType.MOVING_AVERAGE_TIME,
                        filterConstant = 10.0,
                        movingAverageUnit = "sec",
                        filterSummary = FilterType.MOVING_AVERAGE_TIME.getSummary(context, 10.0),
                        isCustomFilterExpanded = false
                    )
                }
            }
            FilterPreset.SMOOTH_30S -> {
                _uiState.update {
                    it.copy(
                        selectedFilterType = FilterType.MOVING_AVERAGE_TIME,
                        filterConstant = 30.0,
                        movingAverageUnit = "sec",
                        filterSummary = FilterType.MOVING_AVERAGE_TIME.getSummary(context, 30.0),
                        isCustomFilterExpanded = false
                    )
                }
            }
            FilterPreset.SESSION_AVG -> {
                _uiState.update {
                    it.copy(
                        selectedFilterType = FilterType.AVERAGE,
                        filterConstant = 1.0,
                        movingAverageUnit = "sec",
                        filterSummary = FilterType.AVERAGE.getSummary(context, 1.0),
                        isCustomFilterExpanded = false
                    )
                }
            }
            FilterPreset.SESSION_MAX -> {
                _uiState.update {
                    it.copy(
                        selectedFilterType = FilterType.MAX_VALUE,
                        filterConstant = 1.0,
                        movingAverageUnit = "sec",
                        filterSummary = FilterType.MAX_VALUE.getSummary(context, 1.0),
                        isCustomFilterExpanded = false
                    )
                }
            }
            FilterPreset.CUSTOM -> {
                _uiState.update {
                    it.copy(isCustomFilterExpanded = true)
                }
            }
        }
    }

    fun onCustomFilterExpandedChanged(isExpanded: Boolean) {
        _uiState.update { it.copy(isCustomFilterExpanded = isExpanded) }
    }

    fun onFilterTypeChanged(newFilterType: FilterType) {
        _uiState.update {
            val adjustedConstant = if (newFilterType == FilterType.EXPONENTIAL_SMOOTHING) {
                if (it.filterConstant <= 0.0 || it.filterConstant > 1.0) 0.8 else it.filterConstant
            } else if (it.selectedFilterType == FilterType.EXPONENTIAL_SMOOTHING &&
                (newFilterType == FilterType.MOVING_AVERAGE_TIME || newFilterType == FilterType.MOVING_AVERAGE_NUMBER)
            ) {
                if (it.filterConstant <= 1.0) 3.0 else it.filterConstant
            } else {
                it.filterConstant
            }
            it.copy(
                selectedFilterType = newFilterType,
                filterConstant = adjustedConstant,
                filterSummary = newFilterType.getSummary(getApplication<Application>().applicationContext, adjustedConstant),
                isCustomFilterExpanded = true
            )
        }
    }

    fun onFilterConstantChanged(newConstant: Double) {
        _uiState.update {
            val validConstant = if (it.selectedFilterType == FilterType.EXPONENTIAL_SMOOTHING) {
                newConstant.coerceIn(0.01, 1.0)
            } else {
                newConstant
            }
            it.copy(
                filterConstant = validConstant,
                filterSummary = it.selectedFilterType.getSummary(getApplication<Application>().applicationContext, validConstant),
                isCustomFilterExpanded = true
            )
        }
    }

    fun onUnitChanged(newUnit: String) {
        _uiState.update {
            it.copy(
                movingAverageUnit = newUnit,
                filterSummary = it.selectedFilterType.getSummary(getApplication<Application>().applicationContext, it.filterConstant),
                isCustomFilterExpanded = true
            )
        }
    }

    fun onConfigureFilterClicked() {
        _uiState.update { it.copy(showFilterConfigDialog = true) }
    }

    fun onFilterConfigDismissed() {
        val context = getApplication<Application>().applicationContext
        val savedInitial = initialConfig

        _uiState.update {
            // when the sensor type and the source device is unchanged
            if (savedInitial != null &&
                it.selectedSensorType == savedInitial.sensorType &&
                it.selectedDeviceId == savedInitial.sourceDeviceId
            ) {
                // then copy the filter stuff from the initial config
                var initialUnit = "sec"
                var displayConstant = savedInitial.filterConstant
                if (savedInitial.filterType == FilterType.MOVING_AVERAGE_TIME) {
                    if (savedInitial.filterConstant >= 60 && savedInitial.filterConstant % 60 == 0.0) {
                        initialUnit = "min"
                        displayConstant = savedInitial.filterConstant / 60
                    }
                } else if (savedInitial.filterType == FilterType.MOVING_AVERAGE_NUMBER) {
                    initialUnit = "samples"
                } else if (savedInitial.filterType == FilterType.EXPONENTIAL_SMOOTHING) {
                    if (displayConstant <= 0.0 || displayConstant > 1.0) {
                        displayConstant = 0.8
                    }
                }
                val initialPreset = resolveFilterPreset(savedInitial.filterType, displayConstant, initialUnit)
                it.copy(
                    showFilterConfigDialog = false,
                    filterSummary = savedInitial.filterType.getSummary(context, savedInitial.filterConstant),
                    selectedFilterType = savedInitial.filterType,
                    filterConstant = displayConstant,
                    movingAverageUnit = initialUnit,
                    isCustomFilterExpanded = (initialPreset == FilterPreset.CUSTOM)
                )
            } else {
                // otherwise, set it to the default for this sensor type
                val defaultFilterConfig = SensorFilterDefaults.getDefaultFilterConfig(
                    it.selectedSensorType ?: SensorType.SPEED_mps
                )
                val defaultFilterType = defaultFilterConfig.filterType
                val defaultConstant = defaultFilterConfig.filterConstant
                val isCustom = resolveFilterPreset(defaultFilterType, defaultConstant, defaultFilterConfig.unit) == FilterPreset.CUSTOM
                it.copy(
                    showFilterConfigDialog = false,
                    filterSummary = defaultFilterType.getSummary(context, defaultConstant),
                    selectedFilterType = defaultFilterType,
                    filterConstant = defaultConstant,
                    movingAverageUnit = defaultFilterConfig.unit,
                    isCustomFilterExpanded = isCustom
                )
            }
        }
    }

    fun onSaveFilterConfig() {
        // nothing to do here.
        // except for removing the ConfigureFilterDialog.
        _uiState.update { it.copy(showFilterConfigDialog = false) }
    }

    private fun getFinalFilterConstant(): Double {
        val state = _uiState.value
        return when (state.selectedFilterType) {
            FilterType.MOVING_AVERAGE_TIME -> {
                if (state.movingAverageUnit == "min") state.filterConstant * 60 else state.filterConstant
            }
            FilterType.EXPONENTIAL_SMOOTHING -> {
                state.filterConstant.coerceIn(0.01, 1.0)
            }
            else -> state.filterConstant
        }
    }

    private fun getFinalFilterType(): FilterType {
        val state = _uiState.value
        return if (state.selectedFilterType == FilterType.MOVING_AVERAGE_TIME && state.movingAverageUnit == "samples") {
            FilterType.MOVING_AVERAGE_NUMBER
        } else {
            state.selectedFilterType
        }
    }

    /**
     * Persists the configured sensor field changes to local database storage via [TrackingViewsRepository]
     * and registers the corresponding runtime telemetry filter in [BANALServiceRepository].
     *
     * <p>Sentinel ID Normalization (Rule 50 / REQ-FIL-014.1): When [EditDialogUiState.selectedDeviceId]
     * is &lt;= 0 (sentinel {@code -1L} representing "Best Sensor"), [newSourceDeviceName] and
     * [newSourceDeviceId] are normalized to {@code null} so [FilterData] resolves the proxy sensor
     * in BANALService and matches database query hashes. Explicit device selections (&gt; 0) retain
     * their device ID and name.</p>
     *
     * Threading: Reads UI state on the main thread and launches asynchronous persistence writes
     * onto [viewModelScope].
     */
    @Suppress("TooGenericExceptionCaught", "LongMethod", "CyclomaticComplexMethod")
    fun saveChanges() {
        Log.i("EditSensorFieldViewModel", "saveChanges(): $tabViewId, $rowNr, $colNr")
        val currentState = _uiState.value
        val sensorType = currentState.selectedSensorType ?: return

        val newSourceDeviceName = if (currentState.selectedDeviceId > 0) currentState.selectedDeviceName else null
        val newSourceDeviceId = if (currentState.selectedDeviceId > 0) currentState.selectedDeviceId else null
        val newSensorType = sensorType
        val newFilterType = getFinalFilterType()
        val newFilterConstant = getFinalFilterConstant()

        // when the filter has changed, the BANALService must create this filter.
        val filterData = FilterData(
            newSourceDeviceName,
            newSensorType,
            newFilterType,
            newFilterConstant,
            newSourceDeviceId ?: -1L
        )
        banalServiceRepository.createFilter(filterData)

        val showValue = if (currentState.isBarSupported || currentState.isGraphSupported) currentState.showValue else true
        val showBar = if (currentState.isBarSupported) currentState.showBar else false
        val showGraph = if (currentState.isGraphSupported) currentState.showGraph else false
        val graphHorizonSeconds = currentState.graphHorizonSeconds
        val colWeight = currentState.colWeight

        val normalizedGraphColor = normalizeGraphColorForSensor(newSensorType, currentState.graphColor)
        val effectiveTileColor = if (currentState.graphColorScope == GraphColorScope.ALL_METRIC) {
            val colorEnum = try {
                TelemetryGraphColor.valueOf(normalizedGraphColor)
            } catch (_: IllegalArgumentException) {
                TelemetryGraphColor.THEME_DEFAULT
            }
            val appContext = getApplication<Application>().applicationContext
            TelemetryGraphColorPreferences.setGraphColor(appContext, newSensorType, colorEnum)
            TrackingViewsDatabaseManager.TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR
        } else {
            normalizedGraphColor
        }

        val zoneDataStoreToPersist = if (hasLocalZoneDisplayEdits) settingsDataStore else null
        val persistApplyAll = isApplyAllZoneDisplay
        val targetsToPersist = dirtyZoneTargets.toList()
        hasLocalZoneDisplayEdits = false
        dirtyZoneTargets.clear()
        isApplyAllZoneDisplay = false

        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                try {
                    if (isNewField) {
                        trackingViewsRepository.insertSensorFieldConfig(
                            tabViewId = tabViewId,
                            rowNr = rowNr,
                            colNr = colNr,
                            newSensorType = newSensorType,
                            newViewSize = currentState.selectedViewSize,
                            newSourceDeviceId = newSourceDeviceId,
                            newSourceDeviceName = newSourceDeviceName,
                            newFilterType = newFilterType,
                            newFilterConstant = newFilterConstant,
                            showValue = showValue,
                            showBar = showBar,
                            colWeight = colWeight,
                            showGraph = showGraph,
                            graphHorizonSeconds = graphHorizonSeconds,
                            graphColor = effectiveTileColor
                        )
                    } else {
                        trackingViewsRepository.updateSensorFieldConfig(
                            sensorFieldId = sensorFieldId,
                            newSensorType = newSensorType,
                            newViewSize = currentState.selectedViewSize,
                            newSourceDeviceId = newSourceDeviceId,
                            newSourceDeviceName = newSourceDeviceName,
                            newFilterType = newFilterType,
                            newFilterConstant = newFilterConstant,
                            showValue = showValue,
                            showBar = showBar,
                            colWeight = colWeight,
                            showGraph = showGraph,
                            graphHorizonSeconds = graphHorizonSeconds,
                            graphColor = effectiveTileColor
                        )
                    }
                    if (zoneDataStoreToPersist != null) {
                        if (persistApplyAll) {
                            currentState.zoneDisplayDraft.persistTo(zoneDataStoreToPersist)
                        } else {
                            for (target in targetsToPersist) {
                                ZoneDisplayOptionsDraft.persistTarget(
                                    dataStore = zoneDataStoreToPersist,
                                    target = target,
                                    options = currentState.zoneDisplayDraft.optionsFor(target)
                                )
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Log.e("EditSensorFieldViewModel", "Failed to persist sensor field changes", t)
                }
            }
        }
    }

    private suspend fun getFullDeviceList(sensorType: SensorType): List<Pair<Long, String>> {
        val context = getApplication<Application>().applicationContext
        val defaultDevice = listOf(-1L to context.getString(R.string.bestSensor))
        val deviceLists = trackingViewsRepository.getDeviceLists(sensorType) ?: return defaultDevice
        val ids = deviceLists.deviceIds ?: return defaultDevice
        val names = deviceLists.names ?: return defaultDevice
        val devices = ids.zip(names).toMutableList()
        devices.add(0, -1L to context.getString(R.string.bestSensor))
        return devices
    }
}

class EditSensorFieldViewModelFactory(
    private val application: Application,
    private val trackingViewsRepository: TrackingViewsRepository,
    private val banalServiceRepository: BANALServiceRepository,
    private val activityType: ActivityType,
    private val sensorFieldId: Long,  // -1 means "New Mode"
    private val tabViewId: Long,
    private val rowNr: Int,
    private val colNr: Int  // -1 means new row
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(EditSensorFieldViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return EditSensorFieldViewModel(application, trackingViewsRepository, banalServiceRepository,
                activityType, sensorFieldId, tabViewId, rowNr, colNr) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

