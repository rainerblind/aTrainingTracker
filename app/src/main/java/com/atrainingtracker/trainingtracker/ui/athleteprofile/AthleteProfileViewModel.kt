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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.repositories.AthleteMetricsRepository

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.CardioPowerTrendSample
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvReadinessTrendMath
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendSeries
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint
import com.atrainingtracker.trainingtracker.physiology.PmcSummaryResult
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.WorkoutThresholds
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Resolves the list of active tab string resource IDs for the Fitness & Physiology hub
 * in daily-workflow priority order (REQ-UI-513.4, REQ-SET-138.2, REQ-HRV-056.1, TST-UI-513.3):
 * 1. Training Load & Fatigue Progression (Banister PMC, conditional on [enablePmcModel])
 * 2. Autonomic Recovery & Readiness (HRV & Readiness)
 * 3. Subjective Morning Recovery & Context (Wellness)
 * 4. Baseline Anthropometrics & Thresholds (Body & Thresholds)
 * 5. Power Curve / Mean Maximal Power (MMP, conditional on [hasMmpBenchmarks])
 * 6. Longitudinal Efficiency (Cardio-Power, conditional on [enableCardioPowerDynamics])
 */
fun resolveFitnessHubTabs(
    enablePmcModel: Boolean,
    enableCardioPowerDynamics: Boolean,
    hasMmpBenchmarks: Boolean = false
): List<Int> = buildList {
    if (enablePmcModel) {
        add(R.string.fitness_tab_pmc)
    }
    add(R.string.fitness_tab_hrv)
    add(R.string.fitness_tab_wellness)
    add(R.string.fitness_tab_body)
    if (hasMmpBenchmarks) {
        add(R.string.fitness_tab_mmp)
    }
    if (enableCardioPowerDynamics) {
        add(R.string.fitness_tab_cardio_power)
    }
}

/**
 * Pure helper resolving which [PlotMetricType] pills are visible in [AthleteProfileScreen]
 * (`REQ-UI-403`, `REQ-SET-136.4`).
 * Ordered to match the cohesive physiological summary-card layout: Body/HR (`WEIGHT`, `HR_REST`),
 * then Power (`FTP`, `POWER_TO_WEIGHT`, and conditional `CP`, `W_PRIME`).
 */
fun resolveVisiblePlotMetrics(enableCriticalPowerModel: Boolean): List<PlotMetricType> =
    if (enableCriticalPowerModel) {
        listOf(
            PlotMetricType.WEIGHT,
            PlotMetricType.HR_REST,
            PlotMetricType.FTP,
            PlotMetricType.POWER_TO_WEIGHT,
            PlotMetricType.CP,
            PlotMetricType.W_PRIME
        )
    } else {
        listOf(
            PlotMetricType.WEIGHT,
            PlotMetricType.HR_REST,
            PlotMetricType.FTP,
            PlotMetricType.POWER_TO_WEIGHT
        )
    }

/**
 * Pure helper resolving the active [PlotMetricType], falling back to [PlotMetricType.WEIGHT]
 * when Critical Power model is disabled and CP or W' was selected (`REQ-UI-403`).
 */
fun resolveEffectivePlotMetric(
    selected: PlotMetricType,
    enableCriticalPowerModel: Boolean
): PlotMetricType =
    if (!enableCriticalPowerModel && (selected == PlotMetricType.CP || selected == PlotMetricType.W_PRIME)) {
        PlotMetricType.WEIGHT
    } else {
        selected
    }

private val PMC_THRESHOLD_METRIC_TYPES = setOf(
    AthleteMetricType.FTP_WATTS,
    AthleteMetricType.HR_REST_BPM,
    AthleteMetricType.HR_MAX_RUN_BPM,
    AthleteMetricType.HR_MAX_BIKE_BPM,
    AthleteMetricType.LTHR_RUN_BPM,
    AthleteMetricType.LTHR_BIKE_BPM
)

/**
 * Resolves the effective metric value at [timestampMs] from an already-sorted (`timestampMs DESC, id DESC`)
 * in-memory [entries] list, matching [com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager.getEntryEffectiveAt]
 * fallback semantics (`timestampMs <= ts`, else latest available) (`REQ-SET-135.3`).
 */
internal fun resolveEffectiveMetricAtInMemory(
    entries: List<AthleteMetricEntry>,
    metricType: AthleteMetricType,
    timestampMs: Long
): Double? {
    if (timestampMs > 0L) {
        val historical = entries.firstOrNull { it.metricType == metricType && it.timestampMs <= timestampMs }
        if (historical != null) return historical.value
    }
    return entries.firstOrNull { it.metricType == metricType }?.value
}

internal fun resolveWorkoutThresholdsInMemory(
    entries: List<AthleteMetricEntry>,
    sportType: BSportType,
    timestampMs: Long,
    fallbackHrMaxBpm: Double?
): WorkoutThresholds {
    val includeCyclingPower = sportType != BSportType.RUN
    val ftp = if (includeCyclingPower) {
        resolveEffectiveMetricAtInMemory(entries, AthleteMetricType.FTP_WATTS, timestampMs)
    } else {
        null
    }
    val hrRest = resolveEffectiveMetricAtInMemory(entries, AthleteMetricType.HR_REST_BPM, timestampMs)
    val hrMax = when (sportType) {
        BSportType.RUN -> resolveEffectiveMetricAtInMemory(
            entries, AthleteMetricType.HR_MAX_RUN_BPM, timestampMs
        ) ?: fallbackHrMaxBpm
        BSportType.BIKE -> resolveEffectiveMetricAtInMemory(
            entries, AthleteMetricType.HR_MAX_BIKE_BPM, timestampMs
        ) ?: fallbackHrMaxBpm
        else -> listOfNotNull(
            resolveEffectiveMetricAtInMemory(entries, AthleteMetricType.HR_MAX_RUN_BPM, timestampMs),
            resolveEffectiveMetricAtInMemory(entries, AthleteMetricType.HR_MAX_BIKE_BPM, timestampMs)
        ).maxOrNull() ?: fallbackHrMaxBpm
    }
    val lthr = when (sportType) {
        BSportType.RUN -> resolveEffectiveMetricAtInMemory(entries, AthleteMetricType.LTHR_RUN_BPM, timestampMs)
        BSportType.BIKE -> resolveEffectiveMetricAtInMemory(entries, AthleteMetricType.LTHR_BIKE_BPM, timestampMs)
        else -> null
    }
    return WorkoutThresholds(
        ftpWatts = ftp,
        hrRestBpm = hrRest,
        hrMaxBpm = hrMax,
        lthrBpm = lthr
    )
}

/**
 * Pure helper resolving which [AthleteMetricType] history filter chips are visible (`REQ-UI-403`).
 */
fun resolveVisibleHistoryFilterMetrics(enableCriticalPowerModel: Boolean): List<AthleteMetricType?> {
    val base = listOf<AthleteMetricType?>(
        null,
        AthleteMetricType.WEIGHT_KG,
        AthleteMetricType.HR_REST_BPM,
        AthleteMetricType.FTP_WATTS
    )
    return if (enableCriticalPowerModel) {
        base + listOf(AthleteMetricType.CP_WATTS, AthleteMetricType.W_PRIME_KJ)
    } else {
        base
    }
}

/**
 * Pure helper resolving the active history filter, falling back to `null` (All)
 * when Critical Power model is disabled and CP or W' was selected (`REQ-UI-403`).
 */
fun resolveEffectiveHistoryFilter(
    selected: AthleteMetricType?,
    enableCriticalPowerModel: Boolean
): AthleteMetricType? {
    val isCpMetric = selected == AthleteMetricType.CP_WATTS || selected == AthleteMetricType.W_PRIME_KJ
    return if (!enableCriticalPowerModel && isCpMetric) null else selected
}

/**
 * Immutable UI state for [AthleteProfileScreen] (`REQ-UI-391.5`, `REQ-UI-401.3`, `REQ-UI-403`).
 */
data class AthleteProfileUiState(
    val latestWeightEntry: AthleteMetricEntry? = null,
    val latestHrRestEntry: AthleteMetricEntry? = null,
    val latestFtpEntry: AthleteMetricEntry? = null,
    val latestCpEntry: AthleteMetricEntry? = null,
    val latestWPrimeEntry: AthleteMetricEntry? = null,
    val latestHrMaxRunEntry: AthleteMetricEntry? = null,
    val latestHrMaxBikeEntry: AthleteMetricEntry? = null,
    val latestLthrRunEntry: AthleteMetricEntry? = null,
    val latestLthrBikeEntry: AthleteMetricEntry? = null,
    val currentPowerToWeight: Double? = null,
    val latestPowerToWeightTimestampMs: Long? = null,
    val selectedPlotMetric: PlotMetricType = PlotMetricType.WEIGHT,
    val selectedTimeRange: MetricsTimeRange = MetricsTimeRange.ALL,
    val selectedPmcTimeRange: MetricsTimeRange = MetricsTimeRange.THREE_MONTHS,
    val plotPoints: List<MetricPlotPoint> = emptyList(),
    val pmcSummary: PmcSummaryResult = PmcSummaryResult(),
    val pmcPlotPoints: List<PmcDailyPoint> = emptyList(),
    val showChronic28dOverlay: Boolean = false,
    val historyFilterMetric: AthleteMetricType? = null,
    val filteredHistory: List<AthleteMetricEntry> = emptyList(),
    val isImperial: Boolean = false,
    val enablePmcModel: Boolean =
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults.DEFAULT_ENABLE_PMC_MODEL,
    val enableCriticalPowerModel: Boolean =
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults.DEFAULT_ENABLE_CRITICAL_POWER_MODEL,
    val enableCardioPowerDynamics: Boolean =
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults.DEFAULT_ENABLE_CARDIO_POWER_DYNAMICS,
    val selectedCardioTrendMetric: CardioTrendMetric = CardioTrendMetric.HR_200W,
    val selectedCardioTimeRange: MetricsTimeRange = MetricsTimeRange.ALL,
    val cardioTrendPoints: List<CardioPlotPoint> = emptyList(),
    val cardioTrendRollingPoints: List<CardioPlotPoint> = emptyList(),
    val cardioTrendYDomain: Pair<Double, Double> = DEFAULT_CARDIO_Y_DOMAIN,
    val hrvReadinessEntries: List<HrvReadinessEntry> = emptyList(),
    val hrvTrendSeries: HrvTrendSeries? = null,
    val selectedHrvPosture: HrvPosture = HrvPosture.SUPINE,
    val selectedHrvMetricMode: HrvTrendMetricMode = HrvTrendMetricMode.LN_RMSSD,
    val showHrvTrainingLoad: Boolean = false,
    val showHrvRestingHr: Boolean = false,
    val hasHrvReadings: Boolean = false,
    val morningCheckEditConfig: MorningCheckEditConfig = MorningCheckEditConfig(),
    val selectedMmpTimeWindow: MmpTimeWindow = MmpTimeWindow.LAST_42_DAYS,
    val selectedMmpBenchmarks: List<AthleteMmpBenchmark> = emptyList(),
    val allTimeMmpBenchmarks: List<AthleteMmpBenchmark> = emptyList(),
    val hasMmpBenchmarks: Boolean = false,
    val selectedMmpDensityGrid: MmpDensityGrid? = null,
    val showMmpDensityHeatmap: Boolean = true,
    val selectedWellnessTimeRange: WellnessTimeRange = WellnessTimeRange.DAYS_14,
    val wellnessVisibility: MorningWellnessVisibilityConfig = MorningWellnessVisibilityConfig(),
    val wellnessTrendSeries: MorningWellnessTrendSeries = MorningWellnessTrendSeries(
        timeRange = WellnessTimeRange.DAYS_14,
        visibility = MorningWellnessVisibilityConfig(),
        days = emptyList()
    ),
    val hasAnyWellnessEntries: Boolean = false,
    val hasLoadedTuningConfig: Boolean = true
)

/**
 * Isolated tab UI state for Body & Thresholds (`REQ-UI-2803.3`).
 */
data class AthleteBodyTabUiState(
    val latestWeightEntry: AthleteMetricEntry? = null,
    val latestHrRestEntry: AthleteMetricEntry? = null,
    val latestFtpEntry: AthleteMetricEntry? = null,
    val latestCpEntry: AthleteMetricEntry? = null,
    val latestWPrimeEntry: AthleteMetricEntry? = null,
    val latestHrMaxRunEntry: AthleteMetricEntry? = null,
    val latestHrMaxBikeEntry: AthleteMetricEntry? = null,
    val latestLthrRunEntry: AthleteMetricEntry? = null,
    val latestLthrBikeEntry: AthleteMetricEntry? = null,
    val currentPowerToWeight: Double? = null,
    val latestPowerToWeightTimestampMs: Long? = null,
    val selectedPlotMetric: PlotMetricType = PlotMetricType.WEIGHT,
    val selectedTimeRange: MetricsTimeRange = MetricsTimeRange.ALL,
    val plotPoints: List<MetricPlotPoint> = emptyList(),
    val historyFilterMetric: AthleteMetricType? = null,
    val filteredHistory: List<AthleteMetricEntry> = emptyList(),
    val isImperial: Boolean = false,
    val enableCriticalPowerModel: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_CRITICAL_POWER_MODEL
)

/**
 * Isolated tab UI state for Banister Performance Management Chart (`REQ-UI-2803.3`).
 */
data class AthletePmcTabUiState(
    val enablePmcModel: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_PMC_MODEL,
    val selectedPmcTimeRange: MetricsTimeRange = MetricsTimeRange.THREE_MONTHS,
    val pmcSummary: PmcSummaryResult = PmcSummaryResult(),
    val pmcPlotPoints: List<PmcDailyPoint> = emptyList(),
    val showChronic28dOverlay: Boolean = false,
    val hasLoadedTuningConfig: Boolean = true
)

/**
 * Expert Settings snapshot governing which manual Morning Check controls are shown in the
 * HRV History Edit Dialog and which default sleep times seed HRV-only backfills (`REQ-HRV-040`,
 * `REQ-HRV-041`).
 */
data class MorningCheckEditConfig(
    val enableSleepDurationAndQuality: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_SLEEP_DURATION_AND_QUALITY,
    val sleepInputMode: SleepInputMode = TuningPreferencesDefaults.DEFAULT_SLEEP_INPUT_MODE,
    val enableMorningEnergy: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_MORNING_ENERGY,
    val enableMuscleSoreness: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_MUSCLE_SORENESS,
    val enableContextTags: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_CONTEXT_TAGS,
    val defaultSleepBedtimeMin: Int = TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_BEDTIME_MIN,
    val defaultSleepWakeMin: Int = TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_WAKE_MIN
) {
    val hasAnyEnabled: Boolean
        get() = enableSleepDurationAndQuality ||
            enableMorningEnergy ||
            enableMuscleSoreness ||
            enableContextTags
}

/**
 * Sorts Morning HRV History rows newest-first (`dateIso` descending, tie-breaking by
 * `timestampMs` descending and `id` descending) without altering ascending chart series
 * (`REQ-HRV-040`, `REQ-HRV-041`).
 */
internal fun sortHrvHistoryNewestFirst(entries: List<HrvReadinessEntry>): List<HrvReadinessEntry> =
    entries.sortedWith(
        compareByDescending<HrvReadinessEntry> { it.dateIso }
            .thenByDescending { it.timestampMs }
            .thenByDescending { it.id }
    )

/**
 * Isolated tab UI state for HRV & Readiness (`REQ-UI-2803.3`, `REQ-HRV-040`, `REQ-HRV-041`).
 */
data class AthleteHrvTabUiState(
    val hrvReadinessEntries: List<HrvReadinessEntry> = emptyList(),
    val hrvTrendSeries: HrvTrendSeries? = null,
    val selectedHrvPosture: HrvPosture = HrvPosture.SUPINE,
    val selectedHrvMetricMode: HrvTrendMetricMode = HrvTrendMetricMode.LN_RMSSD,
    val showHrvTrainingLoad: Boolean = false,
    val showHrvRestingHr: Boolean = false,
    val hasHrvReadings: Boolean = false,
    val morningCheckEditConfig: MorningCheckEditConfig = MorningCheckEditConfig()
)

/**
 * Isolated tab UI state for Cardio-Power Dynamics (`REQ-UI-2803.3`).
 */
data class AthleteCardioTabUiState(
    val enableCardioPowerDynamics: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_CARDIO_POWER_DYNAMICS,
    val selectedCardioTrendMetric: CardioTrendMetric = CardioTrendMetric.HR_200W,
    val selectedCardioTimeRange: MetricsTimeRange = MetricsTimeRange.ALL,
    val cardioTrendPoints: List<CardioPlotPoint> = emptyList(),
    val cardioTrendRollingPoints: List<CardioPlotPoint> = emptyList(),
    val cardioTrendYDomain: Pair<Double, Double> = DEFAULT_CARDIO_Y_DOMAIN
)

private val DEFAULT_CARDIO_Y_DOMAIN: Pair<Double, Double> = 110.0 to 170.0
private const val CARDIO_TREND_MIN_R2 = 0.50

/**
 * Isolated UI state for the Fitness & Physiology Interactive MMP Curve Card (`REQ-SET-138`, `REQ-UI-2803.3`).
 */
data class AthleteMmpUiState(
    val selectedMmpTimeWindow: MmpTimeWindow = MmpTimeWindow.LAST_42_DAYS,
    val selectedMmpBenchmarks: List<AthleteMmpBenchmark> = emptyList(),
    val allTimeMmpBenchmarks: List<AthleteMmpBenchmark> = emptyList(),
    val hasMmpBenchmarks: Boolean = false,
    val selectedMmpDensityGrid: MmpDensityGrid? = null,
    val showMmpDensityHeatmap: Boolean = true
)

/**
 * Isolated UI state for the Fitness & Physiology Wellness tab (`REQ-HRV-056`, `REQ-UI-2803.3`).
 */
data class AthleteWellnessTabUiState(
    val selectedWellnessTimeRange: WellnessTimeRange = WellnessTimeRange.DAYS_14,
    val wellnessVisibility: MorningWellnessVisibilityConfig = MorningWellnessVisibilityConfig(),
    val wellnessTrendSeries: MorningWellnessTrendSeries = MorningWellnessTrendSeries(
        timeRange = WellnessTimeRange.DAYS_14,
        visibility = MorningWellnessVisibilityConfig(),
        days = emptyList()
    ),
    val hasAnyWellnessEntries: Boolean = false,
    val hasLoadedTuningConfig: Boolean = true
)

/**
 * Lightweight root tab-visibility state for [AthleteProfileScreen] (`REQ-UI-2825.1`) so the pager
 * scaffold never collects monolithic [AthleteProfileUiState] at screen root.
 */
data class AthleteHubTabStructureState(
    val enablePmcModel: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_PMC_MODEL,
    val enableCardioPowerDynamics: Boolean = TuningPreferencesDefaults.DEFAULT_ENABLE_CARDIO_POWER_DYNAMICS,
    val hasMmpBenchmarks: Boolean = false,
    val hasLoadedTuningConfig: Boolean = false
)

/**
 * ViewModel driving [AthleteProfileScreen] (`REQ-UI-391.5`, `REQ-UI-399.1`, `REQ-UI-401.3`,
 * `REQ-UI-403`, `REQ-REV-011`, `REQ-UI-2803.3`, `REQ-SET-138`, `REQ-HRV-056`, `REQ-UI-2825.1`).
 *
 * Exposes 6 independent tab-specific [StateFlow]s ([bodyUiState], [pmcUiState], [hrvUiState],
 * [cardioUiState], [mmpUiState], [wellnessUiState]) plus lightweight [hubTabStructureState],
 * executing all heavy analytics off the Main thread on [defaultDispatcher].
 */
class AthleteProfileViewModel @JvmOverloads constructor(
    application: Application,
    private val workoutRepository: WorkoutRepository = WorkoutRepository.getInstance(application),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher =
        if (ioDispatcher === Dispatchers.IO) Dispatchers.Default else ioDispatcher
) : AndroidViewModel(application) {

    private val repository = AthleteMetricsRepository.getInstance(application)
    private val settingsDataStore = SettingsDataStore.getInstance(application)
    private val tuningDataStore = TuningPreferencesDataStore.getInstance(application)
    private val hrvReadinessRepo: HrvReadinessRepository = HrvReadinessRepository.getInstance(application)

    private val _selectedPlotMetric = MutableStateFlow(PlotMetricType.WEIGHT)
    private val _selectedTimeRange = MutableStateFlow(MetricsTimeRange.ALL)
    private val _selectedPmcTimeRange = MutableStateFlow(MetricsTimeRange.THREE_MONTHS)
    private val _showChronic28dOverlay = MutableStateFlow(false)
    private val _selectedCardioTrendMetric = MutableStateFlow(CardioTrendMetric.HR_200W)
    private val _selectedCardioTimeRange = MutableStateFlow(MetricsTimeRange.ALL)
    private val _historyFilterMetric = MutableStateFlow<AthleteMetricType?>(null)
    private val _workoutLoadSamples = MutableStateFlow<List<WorkoutTrainingLoadSample>>(emptyList())
    private val _cardioTrendSamples = MutableStateFlow<List<CardioPowerTrendSample>>(emptyList())
    private val _hrMaxBpm = MutableStateFlow<Int?>(null)
    // Channel.CONFLATED retains 1 pending refresh token even before the consumer starts on ioDispatcher,
    // eliminating cold-start lost-wakeup races while serializing & conflating concurrent analytics reloads.
    private val analyticsRefreshTriggers = Channel<Unit>(Channel.CONFLATED)

    private val _hrvReadinessEntries = MutableStateFlow<List<HrvReadinessEntry>>(emptyList())
    private val _selectedHrvPosture = MutableStateFlow<HrvPosture?>(null)
    private val _selectedHrvModality = MutableStateFlow<HrvSensorModality?>(null)
    private val _selectedHrvMetricMode = MutableStateFlow(HrvTrendMetricMode.LN_RMSSD)
    private val _showHrvTrainingLoad = MutableStateFlow(false)
    private val _showHrvRestingHr = MutableStateFlow(false)
    private val hrvLoadMutex = Mutex()
    @Volatile
    private var hasLoadedInitialHrvEntries = false

    private val _selectedMmpTimeWindow = MutableStateFlow(MmpTimeWindow.LAST_42_DAYS)
    private val _mmpBenchmarksByWindow = MutableStateFlow<Map<MmpTimeWindow, List<AthleteMmpBenchmark>>>(emptyMap())
    private val _mmpDensityByWindow = MutableStateFlow<Map<MmpTimeWindow, MmpDensityGrid>>(emptyMap())
    private val _showMmpDensityHeatmap = MutableStateFlow(true)
    private val _selectedWellnessTimeRange = MutableStateFlow(WellnessTimeRange.DAYS_14)
    private val _lastSleepTimes = MutableStateFlow(
        TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_BEDTIME_MIN to
            TuningPreferencesDefaults.DEFAULT_LAST_SLEEP_WAKE_MIN
    )
    @Volatile
    private var latestTuningConfig: TuningConfig? = null
    @Volatile
    private var skippedCardioQuery: Boolean = false
    @Volatile
    private var skippedTrainingLoadQuery: Boolean = false
    @Volatile
    private var skippedMmpDensityQuery: Boolean = false

    private val isImperialFlow: Flow<Boolean> = observeIsImperialFlow(application)
        .distinctUntilChanged()

    private val enableCriticalPowerFlow = tuningDataStore.tuningConfigFlow
        .map { it.enableCriticalPowerModel }
        .distinctUntilChanged()

    private val enablePmcFlow = tuningDataStore.tuningConfigFlow
        .map { it.enablePmcModel }
        .distinctUntilChanged()

    private val enableCardioFlow = tuningDataStore.tuningConfigFlow
        .map { it.enableCardioPowerDynamics }
        .distinctUntilChanged()

    private val hasMmpBenchmarksFlow = _mmpBenchmarksByWindow
        .map { it[MmpTimeWindow.ALL_TIME].orEmpty().isNotEmpty() }
        .distinctUntilChanged()

    /** Lightweight tab-structure state for [AthleteProfileScreen] root pager (`REQ-UI-2825.1`). */
    val hubTabStructureState: StateFlow<AthleteHubTabStructureState> = combine(
        enablePmcFlow,
        enableCardioFlow,
        hasMmpBenchmarksFlow
    ) { enablePmc, enableCardio, hasMmp ->
        AthleteHubTabStructureState(
            enablePmcModel = enablePmc,
            enableCardioPowerDynamics = enableCardio,
            hasMmpBenchmarks = hasMmp,
            hasLoadedTuningConfig = true
        )
    }.distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AthleteHubTabStructureState(hasLoadedTuningConfig = false)
        )

    private val wellnessVisibilityFlow = tuningDataStore.tuningConfigFlow
        .map { config ->
            MorningWellnessVisibilityConfig(
                showSleepDurationAndQuality = config.enableSleepDurationAndQuality,
                showMorningEnergy = config.enableMorningEnergy,
                showMuscleSoreness = config.enableMuscleSoreness,
                showContextTags = config.enableContextTags
            )
        }
        .distinctUntilChanged()

    private val morningCheckEditConfigFlow = combine(
        tuningDataStore.tuningConfigFlow,
        _lastSleepTimes
    ) { config, (defaultBedMin, defaultWakeMin) ->
        MorningCheckEditConfig(
            enableSleepDurationAndQuality = config.enableSleepDurationAndQuality,
            sleepInputMode = config.sleepInputMode,
            enableMorningEnergy = config.enableMorningEnergy,
            enableMuscleSoreness = config.enableMuscleSoreness,
            enableContextTags = config.enableContextTags,
            defaultSleepBedtimeMin = defaultBedMin,
            defaultSleepWakeMin = defaultWakeMin
        )
    }.distinctUntilChanged()

    private val pmcThresholdEntriesFlow = repository.entriesFlow
        .map { entries -> entries.filter { it.metricType in PMC_THRESHOLD_METRIC_TYPES } }
        .distinctUntilChanged()

    // Align HRV daily load bars with Banister PMC daily TSS (`REQ-PER-033.3`, `REQ-UI-2825.1`).
    private val dailyTrainingLoadsFlow = combine(
        _workoutLoadSamples,
        pmcThresholdEntriesFlow,
        _hrMaxBpm
    ) { workoutSamples, thresholdEntries, hrMaxBpm ->
        buildDailyTrainingLoadsMap(
            workoutSamples = workoutSamples,
            thresholdEntries = thresholdEntries,
            fallbackHrMaxBpm = hrMaxBpm?.toDouble()
        )
    }.flowOn(defaultDispatcher)

    private val bodyFilterSelectionFlow = combine(
        _selectedPlotMetric,
        _selectedTimeRange,
        _historyFilterMetric
    ) { plotMetric, timeRange, historyFilter ->
        BodyFilterSelection(plotMetric, timeRange, historyFilter)
    }

    /** Body & Thresholds isolated state flow (`REQ-UI-2803.3`, `REQ-UI-2825.1`). */
    val bodyUiState: StateFlow<AthleteBodyTabUiState> = combine(
        repository.entriesFlow,
        bodyFilterSelectionFlow,
        enableCriticalPowerFlow,
        isImperialFlow
    ) { entries, selection, enableCp, isImperial ->
        buildBodyTabUiState(entries, selection, enableCp, isImperial)
    }.flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AthleteBodyTabUiState()
        )

    // Banister PMC summary observes physiological load & threshold inputs (Rule 39, REQ-SET-135.3, REQ-UI-2825.1).
    private val pmcSummaryFlow = combine(
        _workoutLoadSamples,
        pmcThresholdEntriesFlow,
        _hrMaxBpm
    ) { workoutSamples, thresholdEntries, hrMaxBpm ->
        val latestFtp = thresholdEntries.firstOrNull { it.metricType == AthleteMetricType.FTP_WATTS }?.value
        val latestHrRest = thresholdEntries.firstOrNull { it.metricType == AthleteMetricType.HR_REST_BPM }?.value
        val fallbackHrMax = hrMaxBpm?.toDouble()
        PowerPhysiologyCalculator.computePerformanceManagementChart(
            workoutSamples = workoutSamples,
            nowMs = System.currentTimeMillis(),
            ftpWatts = latestFtp,
            hrRestBpm = latestHrRest,
            hrMaxBpm = fallbackHrMax,
            zoneId = java.time.ZoneId.systemDefault(),
            thresholdResolver = { sportType, tsMs ->
                resolveWorkoutThresholdsInMemory(thresholdEntries, sportType, tsMs, fallbackHrMax)
            }
        )
    }.flowOn(defaultDispatcher)

    /** Banister PMC isolated state flow (`REQ-UI-2803.3`, `REQ-UI-2825.1`). */
    val pmcUiState: StateFlow<AthletePmcTabUiState> = combine(
        pmcSummaryFlow,
        _selectedPmcTimeRange,
        enablePmcFlow,
        _showChronic28dOverlay
    ) { pmcSummary, pmcTimeRange, enablePmc, showChronic28d ->
        val pmcPlotPoints = AthleteMetricsPlotMath.filterPmcPointsByTimeRange(
            points = pmcSummary.dailyPoints,
            timeRange = pmcTimeRange,
            nowMs = System.currentTimeMillis()
        )
        AthletePmcTabUiState(
            enablePmcModel = enablePmc,
            selectedPmcTimeRange = pmcTimeRange,
            pmcSummary = pmcSummary,
            pmcPlotPoints = pmcPlotPoints,
            showChronic28dOverlay = showChronic28d,
            hasLoadedTuningConfig = true
        )
    }.flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AthletePmcTabUiState(hasLoadedTuningConfig = false)
        )

    private val hrvSelectionAndModeFlow = combine(
        _selectedHrvPosture,
        _selectedHrvModality,
        _selectedHrvMetricMode,
        _showHrvTrainingLoad,
        _showHrvRestingHr
    ) { selectedPosture, selectedModality, metricMode, showTrainingLoad, showRestingHr ->
        HrvChartFilterState(
            selectedPosture = selectedPosture,
            selectedModality = selectedModality,
            metricMode = metricMode,
            showTrainingLoad = showTrainingLoad,
            showRestingHr = showRestingHr
        )
    }

    /** HRV & Readiness isolated state flow (`REQ-UI-2803.3`, `REQ-HRV-040`, `REQ-HRV-041`). */
    val hrvUiState: StateFlow<AthleteHrvTabUiState> = combine(
        _hrvReadinessEntries,
        hrvSelectionAndModeFlow,
        dailyTrainingLoadsFlow,
        morningCheckEditConfigFlow
    ) { hrvEntries, filter, dailyLoads, editConfig ->
        val (defaultPosture, availablePostures) = HrvReadinessTrendMath.resolveAvailablePostures(hrvEntries)
        val postureAvailable = availablePostures.isEmpty() || availablePostures.contains(filter.selectedPosture)
        val postureToUse = if (filter.selectedPosture != null && postureAvailable) {
            filter.selectedPosture
        } else {
            defaultPosture
        }
        val hrvSeries = if (hrvEntries.isNotEmpty()) {
            HrvReadinessTrendMath.calculateTrendSeries(
                entries = hrvEntries,
                selectedPosture = postureToUse,
                metricMode = filter.metricMode,
                dailyTrainingLoads = dailyLoads,
                selectedModality = filter.selectedModality
            )
        } else {
            null
        }
        AthleteHrvTabUiState(
            hrvReadinessEntries = sortHrvHistoryNewestFirst(hrvEntries),
            hrvTrendSeries = hrvSeries,
            selectedHrvPosture = postureToUse,
            selectedHrvMetricMode = filter.metricMode,
            showHrvTrainingLoad = filter.showTrainingLoad,
            showHrvRestingHr = filter.showRestingHr,
            hasHrvReadings = hrvEntries.isNotEmpty(),
            morningCheckEditConfig = editConfig
        )
    }.flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AthleteHrvTabUiState()
        )

    private data class HrvChartFilterState(
        val selectedPosture: HrvPosture?,
        val selectedModality: HrvSensorModality?,
        val metricMode: HrvTrendMetricMode,
        val showTrainingLoad: Boolean,
        val showRestingHr: Boolean
    )

    /** Cardio-Power Dynamics isolated state flow (`REQ-UI-2803.3`). */
    val cardioUiState: StateFlow<AthleteCardioTabUiState> = combine(
        _cardioTrendSamples,
        _selectedCardioTrendMetric,
        _selectedCardioTimeRange,
        enableCardioFlow
    ) { cardioSamples, cardioMetric, cardioRange, enableCardio ->
        val nowMs = System.currentTimeMillis()
        val (cardioPoints, cardioRollingPoints, cardioYDomain) = if (enableCardio && cardioSamples.isNotEmpty()) {
            val allPts = CardioPowerTrendsPlotMath.convertSamplesToPoints(cardioSamples, cardioMetric)
            val allRollingPts = CardioPowerTrendsPlotMath.computeRollingTrend(allPts, windowDays = 30)
            val filteredPts = CardioPowerTrendsPlotMath.filterPointsByTimeRange(allPts, cardioRange, nowMs)
            val rollingPts = CardioPowerTrendsPlotMath.filterPointsByTimeRange(allRollingPts, cardioRange, nowMs)
            val yDomain = CardioPowerTrendsPlotMath.computeOutlierResilientDomain(
                filteredPts.map { it.value },
                cardioMetric
            )
            Triple(filteredPts, rollingPts, yDomain)
        } else {
            val emptyDomain = CardioPowerTrendsPlotMath.computeOutlierResilientDomain(emptyList(), cardioMetric)
            Triple(emptyList(), emptyList(), emptyDomain)
        }
        AthleteCardioTabUiState(
            enableCardioPowerDynamics = enableCardio,
            selectedCardioTrendMetric = cardioMetric,
            selectedCardioTimeRange = cardioRange,
            cardioTrendPoints = cardioPoints,
            cardioTrendRollingPoints = cardioRollingPoints,
            cardioTrendYDomain = cardioYDomain
        )
    }.flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AthleteCardioTabUiState()
        )

    /**
     * Isolated MMP Curve state flow (`REQ-SET-138`, `REQ-SET-140`, `REQ-UI-2803.3`) — switching
     * windows or density toggles triggers zero PMC recomputation.
     */
    val mmpUiState: StateFlow<AthleteMmpUiState> = combine(
        _selectedMmpTimeWindow,
        _mmpBenchmarksByWindow,
        _mmpDensityByWindow,
        _showMmpDensityHeatmap
    ) { selectedWindow, benchmarksByWindow, densityByWindow, showDensity ->
        val allTime = benchmarksByWindow[MmpTimeWindow.ALL_TIME].orEmpty()
        val selected = benchmarksByWindow[selectedWindow].orEmpty()
        val densityGrid = densityByWindow[selectedWindow]?.takeIf { it.isAvailable }
        AthleteMmpUiState(
            selectedMmpTimeWindow = selectedWindow,
            selectedMmpBenchmarks = selected,
            allTimeMmpBenchmarks = allTime,
            hasMmpBenchmarks = allTime.isNotEmpty(),
            selectedMmpDensityGrid = densityGrid,
            showMmpDensityHeatmap = showDensity
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AthleteMmpUiState()
    )

    /** Isolated Morning Wellness tab state flow (`REQ-HRV-056`, `REQ-UI-2803.3`). */
    val wellnessUiState: StateFlow<AthleteWellnessTabUiState> = combine(
        _hrvReadinessEntries,
        _selectedWellnessTimeRange,
        wellnessVisibilityFlow
    ) { entries, timeRange, visibility ->
        val series = MorningWellnessTrendProjector.buildSeries(
            entries = entries,
            timeRange = timeRange,
            visibility = visibility
        )
        val hasAny = MorningWellnessTrendProjector.hasAnyWellnessEntries(entries, visibility)
        AthleteWellnessTabUiState(
            selectedWellnessTimeRange = timeRange,
            wellnessVisibility = visibility,
            wellnessTrendSeries = series,
            hasAnyWellnessEntries = hasAny
        )
    }.flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AthleteWellnessTabUiState()
        )

    /**
     * Unified read-only projection assembling the 6 precomputed isolated [StateFlow]s with
     * zero cross-tab recomputation (`REQ-UI-2803.3`, `REQ-SET-138`, `REQ-HRV-056`).
     */
    val uiState: StateFlow<AthleteProfileUiState> = combine(
        combine(bodyUiState, pmcUiState, hrvUiState, cardioUiState, mmpUiState) { body, pmc, hrv, cardio, mmp ->
            assembleAthleteProfileUiState(body, pmc, hrv, cardio, mmp)
        },
        wellnessUiState
    ) { base, wellness ->
        base.copy(
            selectedWellnessTimeRange = wellness.selectedWellnessTimeRange,
            wellnessVisibility = wellness.wellnessVisibility,
            wellnessTrendSeries = wellness.wellnessTrendSeries,
            hasAnyWellnessEntries = wellness.hasAnyWellnessEntries
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AthleteProfileUiState(hasLoadedTuningConfig = false)
    )

    init {
        viewModelScope.launch {
            repository.initializeAndRefresh()
        }
        viewModelScope.launch {
            settingsDataStore.hrMaxFlow.collect { hrMax ->
                _hrMaxBpm.value = hrMax
            }
        }
        viewModelScope.launch {
            settingsDataStore.mmpDensityHeatmapEnabledFlow.collect { enabled ->
                _showMmpDensityHeatmap.value = enabled
                if (enabled && skippedMmpDensityQuery) {
                    analyticsRefreshTriggers.trySend(Unit)
                }
            }
        }
        viewModelScope.launch {
            try {
                tuningDataStore.tuningConfigFlow.collect { config ->
                    latestTuningConfig = config
                    val needCardioHydrate = config.enableCardioPowerDynamics && skippedCardioQuery
                    val needLoadHydrate = config.enablePmcModel && skippedTrainingLoadQuery
                    if (needCardioHydrate || needLoadHydrate) {
                        analyticsRefreshTriggers.trySend(Unit)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Defensive guard for plain-JVM tests using unstubbed relaxed MockK Flows
            }
        }
        viewModelScope.launch {
            settingsDataStore.hrvTrendShowRestingHrFlow.collect { show ->
                _showHrvRestingHr.value = show
            }
        }
        viewModelScope.launch {
            try {
                settingsDataStore.pmcShowChronic28dOverlayFlow.collect { show ->
                    _showChronic28dOverlay.value = show
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Defensive guard for plain-JVM tests using unstubbed relaxed MockK Flows
            }
        }
        viewModelScope.launch {
            try {
                tuningDataStore.lastSleepTimesFlow.collect { times ->
                    _lastSleepTimes.value = times
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Defensive guard for plain-JVM tests using unstubbed relaxed MockK Flows
            }
        }
        viewModelScope.launch(ioDispatcher) {
            for (ignored in analyticsRefreshTriggers) {
                reloadWorkoutAnalytics()
            }
        }
        viewModelScope.launch(ioDispatcher) {
            // REQ-STB-020.4: Only finished workout changes trigger historical cardio/load SQLite queries.
            // Tracks post-finish analytics/backfill fields (rpe, tss, normalizedPowerWatts, polarSyncPending,
            // cardioPowerDynamics scalars, HR/POWER AVG extrema) in addition to core workout identity/totals.
            val hrShortLabel = runCatching { SensorType.HR.getShortName(getApplication<Application>()) }.getOrNull()
            val powerShortLabel = runCatching {
                SensorType.POWER.getShortName(getApplication<Application>())
            }.getOrNull()
            workoutRepository.allWorkouts
                .map { workouts ->
                    workouts.filter { it.finished }.map { workout ->
                        workout.toFinishedSyncKey(hrShortLabel = hrShortLabel, powerShortLabel = powerShortLabel)
                    }
                }
                .distinctUntilChanged()
                .collect {
                    analyticsRefreshTriggers.trySend(Unit)
                }
        }
        viewModelScope.launch(ioDispatcher) {
            // REQ-DAT-049.4: Authoritative post-commit deletion/finalization notifications ensure PMC,
            // Cardio-Power Trends, and HRV daily training loads recalculate even if allWorkouts is empty.
            workoutRepository.workoutMutationEvents.collect {
                analyticsRefreshTriggers.trySend(Unit)
            }
        }
        viewModelScope.launch(ioDispatcher) {
            reloadLocalHrvEntries(focusNewMorningEntry = false)
            syncHealthConnectHrvInBackground()
        }
        viewModelScope.launch(ioDispatcher) {
            try {
                hrvReadinessRepo.readinessMutationEvents.collect {
                    reloadLocalHrvEntries(focusNewMorningEntry = true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Defensive guard for plain-JVM tests using unstubbed relaxed MockK SharedFlows
            }
        }
    }

    private suspend fun resolveInitialTuningConfig(): TuningConfig =
        runCatchingNonCancellation(TuningConfig()) {
            tuningDataStore.tuningConfigFlow.first().also { latestTuningConfig = it }
        }

    private suspend fun reloadWorkoutAnalytics() {
        val config = latestTuningConfig ?: resolveInitialTuningConfig()
        reloadCardioSamples(config.enableCardioPowerDynamics)
        reloadTrainingLoadSamples(config.enablePmcModel)
        reloadMmpBenchmarksAndDensity(System.currentTimeMillis())
    }

    private fun reloadCardioSamples(enableCardioPowerDynamics: Boolean) {
        if (enableCardioPowerDynamics) {
            skippedCardioQuery = false
            _cardioTrendSamples.value = runCatchingNonCancellation(emptyList()) {
                workoutRepository.getCardioPowerDynamicsFitnessTrendSamples(CARDIO_TREND_MIN_R2)
            }
        } else {
            skippedCardioQuery = true
            _cardioTrendSamples.value = emptyList()
        }
    }

    private fun reloadTrainingLoadSamples(enablePmcModel: Boolean) {
        val needsTrainingLoad = enablePmcModel ||
            _showHrvTrainingLoad.value ||
            _hrvReadinessEntries.value.isNotEmpty()
        if (needsTrainingLoad) {
            skippedTrainingLoadQuery = false
            _workoutLoadSamples.value = runCatchingNonCancellation(emptyList()) {
                workoutRepository.getWorkoutTrainingLoadRecords()
            }
        } else {
            skippedTrainingLoadQuery = true
            _workoutLoadSamples.value = emptyList()
        }
    }

    private fun reloadMmpBenchmarksAndDensity(nowMs: Long) {
        val allTimeBenchmarks = runCatchingNonCancellation(emptyList()) {
            workoutRepository.getAthleteMmpBenchmarks(MmpTimeWindow.ALL_TIME, nowMs)
        }
        if (allTimeBenchmarks.isEmpty()) {
            _mmpBenchmarksByWindow.value = emptyMap()
            _mmpDensityByWindow.value = emptyMap()
            skippedMmpDensityQuery = false
            return
        }
        _mmpBenchmarksByWindow.value = MmpTimeWindow.entries.associateWith { window ->
            if (window == MmpTimeWindow.ALL_TIME) {
                allTimeBenchmarks
            } else {
                runCatchingNonCancellation(emptyList()) {
                    workoutRepository.getAthleteMmpBenchmarks(window, nowMs)
                }
            }
        }
        if (_showMmpDensityHeatmap.value) {
            skippedMmpDensityQuery = false
            _mmpDensityByWindow.value = MmpTimeWindow.entries.associateWith { window ->
                runCatchingNonCancellation(MmpDensityGrid.EMPTY) {
                    workoutRepository.getAthleteMmpDensityGrid(window, nowMs)
                }
            }
        } else {
            skippedMmpDensityQuery = true
            _mmpDensityByWindow.value = emptyMap()
        }
    }

    fun loadHrvData() {
        viewModelScope.launch(ioDispatcher) {
            reloadLocalHrvEntries(focusNewMorningEntry = true)
        }
    }

    private suspend fun reloadLocalHrvEntries(focusNewMorningEntry: Boolean) {
        hrvLoadMutex.withLock {
            val previousHrvMetricIds = _hrvReadinessEntries.value
                .asSequence()
                .filter { it.rmssdMs != null && it.lnRmssd != null }
                .map { it.id }
                .toHashSet()
            val entries = runCatching { hrvReadinessRepo.getAllEntries() }.getOrElse { e ->
                if (e is CancellationException) throw e
                runCatching { android.util.Log.w("AthleteProfileVM", "Local HRV reload failed: ${e.message}") }
                return@withLock
            }
            if (focusNewMorningEntry && hasLoadedInitialHrvEntries) {
                val newestMorningHrv = entries
                    .filter { entry ->
                        entry.id !in previousHrvMetricIds &&
                            entry.rmssdMs != null &&
                            entry.lnRmssd != null &&
                            (entry.artifactRatePct == null ||
                                entry.artifactRatePct <= HrvReadinessTrendMath.MAX_VALID_ARTIFACT_RATE_PCT) &&
                            entry.posture != HrvPosture.OVERNIGHT_WEARABLE
                    }
                    .maxByOrNull { it.timestampMs }
                if (newestMorningHrv != null) {
                    _selectedHrvPosture.value = newestMorningHrv.posture
                    _selectedHrvModality.value = newestMorningHrv.sensorModality
                }
            }
            _hrvReadinessEntries.value = entries
            hasLoadedInitialHrvEntries = true
            if (entries.isNotEmpty() && skippedTrainingLoadQuery) {
                analyticsRefreshTriggers.trySend(Unit)
            }
        }
    }

    private suspend fun syncHealthConnectHrvInBackground() {
        val enabled = runCatchingNonCancellation(false) {
            com.atrainingtracker.trainingtracker.TrainingApplication.isHealthConnectHrvImportEnabled()
        }
        if (!enabled) return
        runCatching {
            com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter.importRecentHrv(
                context = getApplication(),
                daysBack = 14,
                repository = hrvReadinessRepo
            )
        }.onFailure { e ->
            if (e is CancellationException) throw e
            runCatching {
                android.util.Log.w("AthleteProfileVM", "Background Health Connect HRV refresh failed: ${e.message}")
            }
        }
    }

    fun deleteHrvReading(id: Long) {
        viewModelScope.launch(ioDispatcher) {
            hrvReadinessRepo.deleteEntry(id)
        }
    }

    /**
     * Persists edited manual Morning Check wellness fields onto an existing `HrvReadinessEntry` row
     * in-place (`REQ-HRV-040`, `REQ-HRV-041`), strictly preserving all measured HRV fields intact;
     * reactive refresh is driven by [HrvReadinessRepository.readinessMutationEvents] (`REQ-UI-2825.1`).
     */
    fun updateHrvEntryWellness(updatedEntry: HrvReadinessEntry) {
        if (updatedEntry.id <= 0L) return
        viewModelScope.launch(ioDispatcher) {
            val current = try {
                hrvReadinessRepo.getEntryById(updatedEntry.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val safeEntry = if (current != null) {
                current.copy(
                    sleepDurationMin = updatedEntry.sleepDurationMin,
                    sleepQuality1To5 = updatedEntry.sleepQuality1To5,
                    morningEnergy1To5 = updatedEntry.morningEnergy1To5,
                    muscleSoreness1To5 = updatedEntry.muscleSoreness1To5,
                    contextTags = updatedEntry.contextTags,
                    sleepBedtimeMin = updatedEntry.sleepBedtimeMin,
                    sleepWakeMin = updatedEntry.sleepWakeMin
                )
            } else {
                updatedEntry
            }
            hrvReadinessRepo.updateEntry(safeEntry)
        }
    }

    fun selectHrvPosture(posture: HrvPosture) {
        _selectedHrvPosture.value = posture
        _selectedHrvModality.value = null
    }

    fun selectHrvMetricMode(mode: HrvTrendMetricMode) {
        _selectedHrvMetricMode.value = mode
    }

    fun toggleHrvTrainingLoad(show: Boolean) {
        _showHrvTrainingLoad.value = show
        if (show && skippedTrainingLoadQuery) {
            analyticsRefreshTriggers.trySend(Unit)
        }
    }

    /**
     * Toggles the optional Morning Resting HR overlay on `HrvReadinessTrendCard` and persists
     * the athlete's preference to [SettingsDataStore] (`REQ-HRV-057`).
     */
    fun toggleHrvRestingHr(show: Boolean) {
        _showHrvRestingHr.value = show
        viewModelScope.launch {
            settingsDataStore.setHrvTrendShowRestingHr(show)
        }
    }

    fun selectWellnessTimeRange(range: WellnessTimeRange) {
        _selectedWellnessTimeRange.value = range
    }

    fun loadCardioTrendSamples() {
        analyticsRefreshTriggers.trySend(Unit)
    }

    override fun onCleared() {
        super.onCleared()
        analyticsRefreshTriggers.close()
    }

    fun selectCardioTrendMetric(metric: CardioTrendMetric) {
        _selectedCardioTrendMetric.value = metric
    }

    fun selectCardioTimeRange(range: MetricsTimeRange) {
        _selectedCardioTimeRange.value = range
    }

    fun selectPlotMetric(metric: PlotMetricType) {
        _selectedPlotMetric.value = metric
    }

    fun selectMmpTimeWindow(window: MmpTimeWindow) {
        _selectedMmpTimeWindow.value = window
    }

    fun setMmpDensityHeatmapEnabled(enabled: Boolean) {
        _showMmpDensityHeatmap.value = enabled
        if (enabled && skippedMmpDensityQuery) {
            analyticsRefreshTriggers.trySend(Unit)
        }
        viewModelScope.launch {
            settingsDataStore.setMmpDensityHeatmapEnabled(enabled)
        }
    }

    fun selectBodyTimeRange(range: MetricsTimeRange) {
        _selectedTimeRange.value = range
    }

    fun selectTimeRange(range: MetricsTimeRange) {
        if (_selectedTimeRange.value != range) {
            _selectedTimeRange.value = range
        }
        if (_selectedPmcTimeRange.value != range) {
            _selectedPmcTimeRange.value = range
        }
        if (_selectedCardioTimeRange.value != range) {
            _selectedCardioTimeRange.value = range
        }
    }

    fun selectPmcTimeRange(range: MetricsTimeRange) {
        _selectedPmcTimeRange.value = range
    }

    /**
     * Toggles the optional 28d chronic-load overlay curve on [PerformanceManagementChartCard]
     * and persists the athlete's preference to [SettingsDataStore] (`REQ-UI-2814.2`, `ATT-10905`).
     */
    fun setPmcChronic28dOverlayEnabled(enabled: Boolean) {
        _showChronic28dOverlay.value = enabled
        viewModelScope.launch {
            settingsDataStore.setPmcShowChronic28dOverlay(enabled)
        }
    }

    fun selectHistoryFilter(metric: AthleteMetricType?) {
        _historyFilterMetric.value = metric
    }

    fun addEntry(metricType: AthleteMetricType, canonicalValue: Double, timestampMs: Long) {
        viewModelScope.launch {
            repository.addEntry(metricType = metricType, value = canonicalValue, timestampMs = timestampMs)
        }
    }

    fun updateEntry(id: Long, metricType: AthleteMetricType, canonicalValue: Double, timestampMs: Long) {
        viewModelScope.launch {
            repository.updateEntry(
                id = id,
                metricType = metricType,
                value = canonicalValue,
                timestampMs = timestampMs
            )
        }
    }

    fun deleteEntry(id: Long, metricType: AthleteMetricType) {
        viewModelScope.launch {
            repository.deleteEntry(id = id, metricType = metricType)
        }
    }
}

private inline fun <T> runCatchingNonCancellation(fallback: T, block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    fallback
}

private data class BodyFilterSelection(
    val plotMetric: PlotMetricType,
    val timeRange: MetricsTimeRange,
    val historyFilter: AthleteMetricType?
)

private fun buildBodyTabUiState(
    entries: List<AthleteMetricEntry>,
    selection: BodyFilterSelection,
    enableCp: Boolean,
    isImperial: Boolean
): AthleteBodyTabUiState {
    val plotMetric = resolveEffectivePlotMetric(selection.plotMetric, enableCp)
    val historyFilter = resolveEffectiveHistoryFilter(selection.historyFilter, enableCp)
    val latestWeight = entries.firstOrNull { it.metricType == AthleteMetricType.WEIGHT_KG }
    val latestFtp = entries.firstOrNull { it.metricType == AthleteMetricType.FTP_WATTS }
    val latestWPerKgTs = if (latestFtp != null && latestWeight != null) {
        maxOf(latestFtp.timestampMs, latestWeight.timestampMs)
    } else {
        null
    }
    val plotPoints = AthleteMetricsPlotMath.filterAndConvertSeries(
        entries = entries,
        metricType = plotMetric,
        timeRange = selection.timeRange,
        nowMs = System.currentTimeMillis(),
        isImperial = isImperial
    )
    val visibleEntries = if (enableCp) {
        entries
    } else {
        entries.filter {
            it.metricType != AthleteMetricType.CP_WATTS && it.metricType != AthleteMetricType.W_PRIME_KJ
        }
    }
    val filteredHistory = if (historyFilter == null) {
        visibleEntries
    } else {
        visibleEntries.filter { it.metricType == historyFilter }
    }
    return AthleteBodyTabUiState(
        latestWeightEntry = latestWeight,
        latestHrRestEntry = entries.firstOrNull { it.metricType == AthleteMetricType.HR_REST_BPM },
        latestFtpEntry = latestFtp,
        latestCpEntry = entries.firstOrNull { it.metricType == AthleteMetricType.CP_WATTS },
        latestWPrimeEntry = entries.firstOrNull { it.metricType == AthleteMetricType.W_PRIME_KJ },
        latestHrMaxRunEntry = entries.firstOrNull { it.metricType == AthleteMetricType.HR_MAX_RUN_BPM },
        latestHrMaxBikeEntry = entries.firstOrNull { it.metricType == AthleteMetricType.HR_MAX_BIKE_BPM },
        latestLthrRunEntry = entries.firstOrNull { it.metricType == AthleteMetricType.LTHR_RUN_BPM },
        latestLthrBikeEntry = entries.firstOrNull { it.metricType == AthleteMetricType.LTHR_BIKE_BPM },
        currentPowerToWeight = AthleteMetricsPlotMath.computeCurrentPowerToWeight(
            latestFtpWatts = latestFtp?.value,
            latestWeightKg = latestWeight?.value
        ),
        latestPowerToWeightTimestampMs = latestWPerKgTs,
        selectedPlotMetric = plotMetric,
        selectedTimeRange = selection.timeRange,
        plotPoints = plotPoints,
        historyFilterMetric = historyFilter,
        filteredHistory = filteredHistory,
        isImperial = isImperial,
        enableCriticalPowerModel = enableCp
    )
}

private fun assembleAthleteProfileUiState(
    body: AthleteBodyTabUiState,
    pmc: AthletePmcTabUiState,
    hrv: AthleteHrvTabUiState,
    cardio: AthleteCardioTabUiState,
    mmp: AthleteMmpUiState
): AthleteProfileUiState = AthleteProfileUiState(
    latestWeightEntry = body.latestWeightEntry,
    latestHrRestEntry = body.latestHrRestEntry,
    latestFtpEntry = body.latestFtpEntry,
    latestCpEntry = body.latestCpEntry,
    latestWPrimeEntry = body.latestWPrimeEntry,
    latestHrMaxRunEntry = body.latestHrMaxRunEntry,
    latestHrMaxBikeEntry = body.latestHrMaxBikeEntry,
    latestLthrRunEntry = body.latestLthrRunEntry,
    latestLthrBikeEntry = body.latestLthrBikeEntry,
    currentPowerToWeight = body.currentPowerToWeight,
    latestPowerToWeightTimestampMs = body.latestPowerToWeightTimestampMs,
    selectedPlotMetric = body.selectedPlotMetric,
    selectedTimeRange = body.selectedTimeRange,
    selectedPmcTimeRange = pmc.selectedPmcTimeRange,
    plotPoints = body.plotPoints,
    pmcSummary = pmc.pmcSummary,
    pmcPlotPoints = pmc.pmcPlotPoints,
    showChronic28dOverlay = pmc.showChronic28dOverlay,
    historyFilterMetric = body.historyFilterMetric,
    filteredHistory = body.filteredHistory,
    isImperial = body.isImperial,
    enablePmcModel = pmc.enablePmcModel,
    enableCriticalPowerModel = body.enableCriticalPowerModel,
    enableCardioPowerDynamics = cardio.enableCardioPowerDynamics,
    selectedCardioTrendMetric = cardio.selectedCardioTrendMetric,
    selectedCardioTimeRange = cardio.selectedCardioTimeRange,
    cardioTrendPoints = cardio.cardioTrendPoints,
    cardioTrendRollingPoints = cardio.cardioTrendRollingPoints,
    cardioTrendYDomain = cardio.cardioTrendYDomain,
    hrvReadinessEntries = hrv.hrvReadinessEntries,
    hrvTrendSeries = hrv.hrvTrendSeries,
    selectedHrvPosture = hrv.selectedHrvPosture,
    selectedHrvMetricMode = hrv.selectedHrvMetricMode,
    showHrvTrainingLoad = hrv.showHrvTrainingLoad,
    showHrvRestingHr = hrv.showHrvRestingHr,
    hasHrvReadings = hrv.hasHrvReadings,
    morningCheckEditConfig = hrv.morningCheckEditConfig,
    selectedMmpTimeWindow = mmp.selectedMmpTimeWindow,
    selectedMmpBenchmarks = mmp.selectedMmpBenchmarks,
    allTimeMmpBenchmarks = mmp.allTimeMmpBenchmarks,
    hasMmpBenchmarks = mmp.hasMmpBenchmarks,
    selectedMmpDensityGrid = mmp.selectedMmpDensityGrid,
    showMmpDensityHeatmap = mmp.showMmpDensityHeatmap,
    hasLoadedTuningConfig = pmc.hasLoadedTuningConfig
)

private fun buildDailyTrainingLoadsMap(
    workoutSamples: List<WorkoutTrainingLoadSample>,
    thresholdEntries: List<AthleteMetricEntry>,
    fallbackHrMaxBpm: Double?
): Map<String, Double> {
    if (workoutSamples.isEmpty()) return emptyMap()
    val latestFtp = thresholdEntries.firstOrNull { it.metricType == AthleteMetricType.FTP_WATTS }?.value
    val latestHrRest = thresholdEntries.firstOrNull { it.metricType == AthleteMetricType.HR_REST_BPM }?.value
    val zoneId = java.time.ZoneId.systemDefault()
    val dailyLoads = mutableMapOf<String, Double>()
    for (sample in workoutSamples) {
        if (sample.timestampMs <= 0L) continue
        val resolved = resolveWorkoutThresholdsInMemory(
            entries = thresholdEntries,
            sportType = sample.bSportType,
            timestampMs = sample.timestampMs,
            fallbackHrMaxBpm = fallbackHrMaxBpm
        )
        val load = PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(
            sample = sample,
            ftpWatts = resolved.ftpWatts ?: latestFtp,
            hrRestBpm = resolved.hrRestBpm ?: latestHrRest,
            hrMaxBpm = resolved.hrMaxBpm ?: fallbackHrMaxBpm,
            lthrBpm = resolved.lthrBpm
        )
        if (load > 0.0) {
            runCatching {
                val dateIso = java.time.Instant.ofEpochMilli(sample.timestampMs)
                    .atZone(zoneId)
                    .toLocalDate()
                    .toString()
                dailyLoads[dateIso] = (dailyLoads[dateIso] ?: 0.0) + load
            }
        }
    }
    return dailyLoads
}
