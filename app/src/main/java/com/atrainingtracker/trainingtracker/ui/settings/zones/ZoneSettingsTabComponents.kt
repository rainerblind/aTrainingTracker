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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.repositories.AthleteMetricsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.settings.AppLanguageSettingsHelper
import com.atrainingtracker.trainingtracker.ui.settings.HrMethod
import com.atrainingtracker.trainingtracker.ui.settings.ZoneCalculatorDialog
import com.atrainingtracker.trainingtracker.ui.settings.ZoneCalculatorStateHolder
import com.atrainingtracker.trainingtracker.ui.settings.ZoneDisplayOptionsToggleList
import com.atrainingtracker.trainingtracker.ui.settings.ZoneProfileTarget
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeMath
import com.atrainingtracker.trainingtracker.zones.ValidationResult
import com.atrainingtracker.trainingtracker.zones.ZoneValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ZONE_CARD_SURFACE_ALPHA = 0.4f
private const val W_PRIME_TIER_Z1_PCT = 90
private const val W_PRIME_TIER_Z2_PCT = 65
private const val W_PRIME_TIER_Z3_PCT = 35
private const val W_PRIME_TIER_Z4_PCT = 18
private const val W_PRIME_TIER_Z5_PCT = 5
private const val PERCENT_DIVISOR = 100.0
private const val PREVIEW_TIMESTAMP_MS = 1_000L
private const val ZONE_IDX_1 = 1
private const val ZONE_IDX_2 = 2
private const val ZONE_IDX_3 = 3
private const val ZONE_IDX_4 = 4
private const val ZONE_IDX_5 = 5
private const val ZONE_IDX_6 = 6

/**
 * W'bal cockpit zone display options & live 5-zone preview section rendered inside the
 * `Power (Bike)` Zones Settings tab when Critical Power / W' model is enabled
 * (`REQ-UI-2783.3`, `REQ-UI-416.4`, `ATT-9727`, `REQ-SET-159.3`).
 */
@Composable
fun WPrimeZoneDisplaySection(
    displayOptions: ZoneDisplayOptions,
    onUpdateDisplayOptions: (ZoneDisplayOptions) -> Unit,
    onApplyToAll: () -> Unit,
    totalWPrimeKj: Double = SettingsDataStore.DEFAULT_W_PRIME_KJ.toDouble(),
    modifier: Modifier = Modifier
) {
    val safeTotalKj = totalWPrimeKj.takeIf { it.isFinite() && it > 0.0 }
        ?: SettingsDataStore.DEFAULT_W_PRIME_KJ.toDouble()
    val previewTiers = remember {
        listOf(
            W_PRIME_TIER_Z1_PCT to TTColor.Zone1,
            W_PRIME_TIER_Z2_PCT to TTColor.Zone2,
            W_PRIME_TIER_Z3_PCT to TTColor.Zone3,
            W_PRIME_TIER_Z4_PCT to TTColor.Zone4,
            W_PRIME_TIER_Z5_PCT to TTColor.Zone5
        )
    }
    var selectedTierIndex by rememberSaveable { mutableIntStateOf(1) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("WPrimeZoneDisplaySection"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = ZONE_CARD_SURFACE_ALPHA))
        Text(
            text = stringResource(R.string.w_prime_zone_display_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
        )
        WPrimeDisplayOptionsCard(
            displayOptions = displayOptions,
            onUpdateDisplayOptions = onUpdateDisplayOptions
        )
        OutlinedButton(
            onClick = onApplyToAll,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("w_prime_zone_display_apply_all")
        ) {
            Text(
                text = stringResource(R.string.zone_display_apply_all),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        WPrimePreviewTileSection(
            previewTiers = previewTiers,
            selectedTierIndex = selectedTierIndex,
            onSelectTier = { selectedTierIndex = it },
            safeTotalKj = safeTotalKj,
            displayOptions = displayOptions
        )
    }
}

@Composable
private fun WPrimeDisplayOptionsCard(
    displayOptions: ZoneDisplayOptions,
    onUpdateDisplayOptions: (ZoneDisplayOptions) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = ZONE_CARD_SURFACE_ALPHA)
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            ZoneDisplayOptionsToggleList(
                displayOptions = displayOptions,
                onUpdateDisplayOptions = onUpdateDisplayOptions,
                showGaugeToggle = false,
                showThresholdMarkersToggle = false
            ) { label, checked, onCheckedChange ->
                ZoneDisplayToggleRow(label = label, checked = checked, onCheckedChange = onCheckedChange)
            }
        }
    }
}

@Composable
private fun WPrimePreviewTileSection(
    previewTiers: List<Pair<Int, androidx.compose.ui.graphics.Color>>,
    selectedTierIndex: Int,
    onSelectTier: (Int) -> Unit,
    safeTotalKj: Double,
    displayOptions: ZoneDisplayOptions
) {
    Text(
        text = stringResource(R.string.zone_display_preview_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        previewTiers.forEachIndexed { index, (pct, zoneColor) ->
            ZonePreviewPill(
                label = stringResource(R.string.w_prime_battery_pct, pct),
                zoneColor = zoneColor,
                selected = selectedTierIndex == index,
                onClick = { onSelectTier(index) },
                modifier = Modifier.weight(1f)
            )
        }
    }
    val safeIndex = selectedTierIndex.coerceIn(0, previewTiers.lastIndex)
    val previewPct = previewTiers[safeIndex].first
    val previewRemainingKj = safeTotalKj * (previewPct / PERCENT_DIVISOR)
    val previewBatteryState = WPrimeBatteryMath.calculateBatteryState(
        remainingKj = previewRemainingKj,
        totalKj = safeTotalKj,
        timestampMs = PREVIEW_TIMESTAMP_MS,
        nowMs = PREVIEW_TIMESTAMP_MS
    )
    val previewFieldState = SensorFieldState(
        configHash = 0,
        sensorFieldId = 0,
        rowNr = 0,
        colNr = 0,
        viewSize = ViewSize.NORMAL,
        label = stringResource(R.string.w_prime_bal_short),
        filterDescription = "",
        value = String.format(
            AppLanguageSettingsHelper.resolvePrimaryLocale(LocalConfiguration.current),
            "%.1f",
            previewRemainingKj
        ),
        units = stringResource(R.string.athlete_profile_unit_kj),
        zoneColor = previewBatteryState.batteryColor,
        zoneDisplayOptions = displayOptions,
        wPrimeBatteryState = previewBatteryState,
        sensorType = SensorType.W_PRIME_BAL,
        showValue = true,
        showBar = true
    )
    ZoneLivePreviewTileCard(fieldState = previewFieldState)
}

/**
 * Reusable single-zone profile tab content composable (`REQ-UI-397.2`, `ATT-3851`, `REQ-SET-159.3`).
 */
@Composable
fun ZoneProfileTabContent(
    zoneType: ZoneType,
    showCalculatorDialog: Boolean,
    onDismissCalculatorDialog: () -> Unit,
    onOpenCalculatorDialog: () -> Unit = {},
    calculatorThresholdOverrides: Map<AthleteMetricType, Double> = emptyMap(),
    viewModel: ZonesSettingsViewModel = viewModel()
) {
    val context = LocalContext.current
    val dataStore = viewModel.dataStore
    val scope = rememberCoroutineScope()

    val allProfiles by viewModel.allProfiles.collectAsState()
    val tuningConfig by viewModel.tuningConfigFlow.collectAsState()
    val wPrimeDisplayOptions by viewModel.wPrimeDisplayOptions.collectAsState()
    val currentProfile = allProfiles.find { it.type == zoneType }
    val isCustomized by dataStore.isZoneCustomizedFlow(zoneType).collectAsState(initial = false)
    val storedHrMethod by dataStore.hrCalcMethodFlow.collectAsState(initial = null)
    val thresholdValues = collectZoneThresholdValues(dataStore = dataStore, zoneType = zoneType)

    if (currentProfile == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        ZoneProfileLoadedContent(
            zoneType = zoneType,
            currentProfile = currentProfile,
            tuningConfig = tuningConfig,
            thresholdValues = thresholdValues,
            wPrimeDisplayOptions = wPrimeDisplayOptions,
            onOpenCalculatorDialog = onOpenCalculatorDialog,
            viewModel = viewModel
        )
    }

    if (showCalculatorDialog) {
        ZoneProfileCalculatorHost(
            zoneType = zoneType,
            isCustomized = isCustomized,
            thresholdValues = thresholdValues,
            storedHrMethod = storedHrMethod,
            calculatorThresholdOverrides = calculatorThresholdOverrides,
            context = context,
            dataStore = dataStore,
            scope = scope,
            viewModel = viewModel,
            onDismiss = onDismissCalculatorDialog
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun ZoneProfileLoadedContent(
    zoneType: ZoneType,
    currentProfile: com.atrainingtracker.trainingtracker.settings.ZoneProfileState,
    tuningConfig: com.atrainingtracker.trainingtracker.settings.TuningConfig,
    thresholdValues: ZoneThresholdsValues,
    wPrimeDisplayOptions: ZoneDisplayOptions,
    onOpenCalculatorDialog: () -> Unit,
    viewModel: ZonesSettingsViewModel
) {
    val liveThresholdMarkers = rememberLiveThresholdMarkers(currentProfile, tuningConfig, thresholdValues)
    val wPrimeSection = buildWPrimeSectionOrNull(
        zoneType = zoneType,
        tuningConfig = tuningConfig,
        wPrimeDisplayOptions = wPrimeDisplayOptions,
        wPrimeKj = thresholdValues.wPrimeKj,
        viewModel = viewModel
    )
    SettingsScreenContent(
        z1Max = currentProfile.z1,
        z2Max = currentProfile.z2,
        z3Max = currentProfile.z3,
        z4Max = currentProfile.z4,
        z5Max = currentProfile.z5,
        z6Max = currentProfile.z6,
        displayOptions = currentProfile.displayOptions,
        zoneType = currentProfile.type,
        onUpdateZone1Max = { viewModel.updateThreshold(zoneType, ZONE_IDX_1, it) },
        onUpdateZone2Max = { viewModel.updateThreshold(zoneType, ZONE_IDX_2, it) },
        onUpdateZone3Max = { viewModel.updateThreshold(zoneType, ZONE_IDX_3, it) },
        onUpdateZone4Max = { viewModel.updateThreshold(zoneType, ZONE_IDX_4, it) },
        onUpdateZone5Max = { viewModel.updateThreshold(zoneType, ZONE_IDX_5, it) },
        onUpdateZone6Max = { viewModel.updateThreshold(zoneType, ZONE_IDX_6, it) },
        onUpdateDisplayOptions = { viewModel.updateDisplayOptions(zoneType, it) },
        thresholdsSection = {
            PhysiologicalThresholdsCard(
                zoneType = zoneType,
                tuningConfig = tuningConfig,
                values = thresholdValues,
                onSaveThreshold = { metricType, value -> viewModel.savePhysiologicalThreshold(metricType, value) },
                onSaveCpAndWPrime = { cp, wPrime -> viewModel.saveCpAndWPrimeEstimate(cp, wPrime) },
                onOpenRecalculateDialog = onOpenCalculatorDialog
            )
        },
        thresholdMarkers = liveThresholdMarkers,
        wPrimeDisplaySection = wPrimeSection
    )
}

@Composable
private fun rememberLiveThresholdMarkers(
    currentProfile: com.atrainingtracker.trainingtracker.settings.ZoneProfileState,
    tuningConfig: com.atrainingtracker.trainingtracker.settings.TuningConfig,
    thresholdValues: ZoneThresholdsValues
): List<com.atrainingtracker.trainingtracker.ui.tracking.ZoneThresholdMarker> {
    val currentCutoffs = if (currentProfile.type == ZoneType.PWR_BIKE) {
        listOf(
            currentProfile.z1,
            currentProfile.z2,
            currentProfile.z3,
            currentProfile.z4,
            currentProfile.z5,
            currentProfile.z6
        )
    } else {
        listOf(currentProfile.z1, currentProfile.z2, currentProfile.z3, currentProfile.z4)
    }
    return remember(currentProfile.type, currentCutoffs, tuningConfig, thresholdValues) {
        ZoneGaugeMath.calculateThresholdMarkers(
            zoneType = currentProfile.type,
            cutoffs = currentCutoffs,
            tuningConfig = tuningConfig,
            ftp = thresholdValues.ftp,
            cpWatts = thresholdValues.cp,
            lt1PwrBike = thresholdValues.lt1PwrBike,
            hrMax = thresholdValues.hrMax,
            lthr = thresholdValues.lthr,
            lt1Hr = thresholdValues.lt1Hr
        )
    }
}

private fun buildWPrimeSectionOrNull(
    zoneType: ZoneType,
    tuningConfig: com.atrainingtracker.trainingtracker.settings.TuningConfig,
    wPrimeDisplayOptions: ZoneDisplayOptions,
    wPrimeKj: Float?,
    viewModel: ZonesSettingsViewModel
): (@Composable () -> Unit)? = if (zoneType == ZoneType.PWR_BIKE && tuningConfig.enableCriticalPowerModel) {
    {
        WPrimeZoneDisplaySection(
            displayOptions = wPrimeDisplayOptions,
            onUpdateDisplayOptions = viewModel::updateWPrimeDisplayOptions,
            onApplyToAll = {
                viewModel.applyZoneDisplayOptionsToAll(
                    ZoneProfileTarget.W_PRIME_BAL,
                    wPrimeDisplayOptions
                )
            },
            totalWPrimeKj = (wPrimeKj ?: SettingsDataStore.DEFAULT_W_PRIME_KJ).toDouble()
        )
    }
} else {
    null
}

@Composable
private fun collectZoneThresholdValues(
    dataStore: SettingsDataStore,
    zoneType: ZoneType
): ZoneThresholdsValues {
    val storedFtp by dataStore.ftpFlow.collectAsState(initial = null)
    val storedCp by dataStore.cpWattsFlow.collectAsState(initial = null)
    val storedWPrime by dataStore.wPrimeKjFlow.collectAsState(initial = null)
    val storedLt1PwrBike by dataStore.lt1PwrBikeFlow.collectAsState(initial = null)
    val storedHrMaxRun by dataStore.hrMaxRunFlow.collectAsState(initial = null)
    val storedHrMaxBike by dataStore.hrMaxBikeFlow.collectAsState(initial = null)
    val storedHrMaxLegacy by dataStore.hrMaxFlow.collectAsState(initial = null)
    val storedHrRest by dataStore.hrRestFlow.collectAsState(initial = null)
    val storedLthrRun by dataStore.lthrRunFlow.collectAsState(initial = null)
    val storedLthrBike by dataStore.lthrBikeFlow.collectAsState(initial = null)
    val storedLt1HrRun by dataStore.lt1HrRunFlow.collectAsState(initial = null)
    val storedLt1HrBike by dataStore.lt1HrBikeFlow.collectAsState(initial = null)

    val storedHrMax = when (zoneType) {
        ZoneType.HR_RUN -> storedHrMaxRun ?: storedHrMaxLegacy
        ZoneType.HR_BIKE -> storedHrMaxBike ?: storedHrMaxLegacy
        ZoneType.PWR_BIKE -> storedHrMaxLegacy
    }
    val storedLthr = when (zoneType) {
        ZoneType.HR_RUN -> storedLthrRun
        ZoneType.HR_BIKE -> storedLthrBike
        ZoneType.PWR_BIKE -> null
    }
    val storedLt1Hr = when (zoneType) {
        ZoneType.HR_RUN -> storedLt1HrRun
        ZoneType.HR_BIKE -> storedLt1HrBike
        ZoneType.PWR_BIKE -> null
    }
    return remember(
        storedFtp,
        storedCp,
        storedWPrime,
        storedLt1PwrBike,
        storedHrMax,
        storedHrRest,
        storedLthr,
        storedLt1Hr
    ) {
        ZoneThresholdsValues(
            ftp = storedFtp,
            cp = storedCp,
            wPrimeKj = storedWPrime,
            lt1PwrBike = storedLt1PwrBike,
            hrMax = storedHrMax,
            hrRest = storedHrRest,
            lthr = storedLthr,
            lt1Hr = storedLt1Hr
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun ZoneProfileCalculatorHost(
    zoneType: ZoneType,
    isCustomized: Boolean,
    thresholdValues: ZoneThresholdsValues,
    storedHrMethod: String?,
    calculatorThresholdOverrides: Map<AthleteMetricType, Double>,
    context: Context,
    dataStore: SettingsDataStore,
    scope: CoroutineScope,
    viewModel: ZonesSettingsViewModel,
    onDismiss: () -> Unit
) {
    val holder = remember(zoneType) {
        createZoneCalculatorStateHolder(
            zoneType = zoneType,
            isCustomized = isCustomized,
            thresholdValues = thresholdValues,
            storedHrMethod = storedHrMethod,
            overrides = calculatorThresholdOverrides
        )
    }
    ZoneCalculatorDialog(
        holder = holder,
        onDismiss = onDismiss,
        onSavePower = { ftp, cutoffs ->
            saveCalculatedPowerZones(scope, context, dataStore, viewModel, holder, ftp, cutoffs, onDismiss)
        },
        onSaveHeartRateThresholds = { lthr, lt1Hr ->
            saveHeartRateThresholds(zoneType, lthr, lt1Hr, viewModel)
        },
        onSaveHeartRate = { zType, hrMax, hrRest, method, cutoffs ->
            saveCalculatedHeartRateZones(
                scope = scope,
                context = context,
                dataStore = dataStore,
                viewModel = viewModel,
                holder = holder,
                zType = zType,
                hrMax = hrMax,
                hrRest = hrRest,
                method = method,
                cutoffs = cutoffs,
                onDismiss = onDismiss
            )
        }
    )
}

private fun createZoneCalculatorStateHolder(
    zoneType: ZoneType,
    isCustomized: Boolean,
    thresholdValues: ZoneThresholdsValues,
    storedHrMethod: String?,
    overrides: Map<AthleteMetricType, Double>
): ZoneCalculatorStateHolder {
    val isRun = zoneType == ZoneType.HR_RUN
    val hrMaxKey = if (isRun) AthleteMetricType.HR_MAX_RUN_BPM else AthleteMetricType.HR_MAX_BIKE_BPM
    val lthrKey = if (isRun) AthleteMetricType.LTHR_RUN_BPM else AthleteMetricType.LTHR_BIKE_BPM
    val lt1Key = if (isRun) AthleteMetricType.LT1_HR_RUN_BPM else AthleteMetricType.LT1_HR_BIKE_BPM
    return ZoneCalculatorStateHolder(
        zoneType = zoneType,
        initialCustomized = isCustomized,
        initialFtp = resolveThresholdOverride(overrides, AthleteMetricType.FTP_WATTS, thresholdValues.ftp),
        initialHrMax = resolveThresholdOverride(overrides, hrMaxKey, thresholdValues.hrMax),
        initialHrRest = resolveThresholdOverride(overrides, AthleteMetricType.HR_REST_BPM, thresholdValues.hrRest),
        initialLthr = resolveThresholdOverride(overrides, lthrKey, thresholdValues.lthr),
        initialLt1Hr = resolveThresholdOverride(overrides, lt1Key, thresholdValues.lt1Hr),
        initialHrMethod = parseHrMethod(storedHrMethod)
    )
}

private fun resolveThresholdOverride(
    overrides: Map<AthleteMetricType, Double>,
    key: AthleteMetricType,
    fallback: Int?
): Int? = overrides[key]?.let { Math.round(it).toInt() } ?: fallback

private fun parseHrMethod(storedHrMethod: String?): HrMethod = when (storedHrMethod) {
    "MAX_HR" -> HrMethod.MAX_HR
    "LTHR" -> HrMethod.LTHR
    "HRVT_ANCHORS" -> HrMethod.THRESHOLD_ANCHORED
    else -> HrMethod.KARVONEN
}

private fun saveHeartRateThresholds(
    zoneType: ZoneType,
    lthr: Int?,
    lt1Hr: Int?,
    viewModel: ZonesSettingsViewModel
) {
    val lthrMetric = if (zoneType == ZoneType.HR_RUN) {
        AthleteMetricType.LTHR_RUN_BPM
    } else {
        AthleteMetricType.LTHR_BIKE_BPM
    }
    val lt1Metric = if (zoneType == ZoneType.HR_RUN) {
        AthleteMetricType.LT1_HR_RUN_BPM
    } else {
        AthleteMetricType.LT1_HR_BIKE_BPM
    }
    if (lthr != null && lthrMetric.isValidMetricValue(lthr.toDouble())) {
        viewModel.savePhysiologicalThreshold(lthrMetric, lthr.toDouble(), debounceMs = 0L)
    }
    if (lt1Hr != null && lt1Metric.isValidMetricValue(lt1Hr.toDouble())) {
        viewModel.savePhysiologicalThreshold(lt1Metric, lt1Hr.toDouble(), debounceMs = 0L)
    }
}

@Suppress("LongParameterList")
private fun saveCalculatedPowerZones(
    scope: CoroutineScope,
    context: Context,
    dataStore: SettingsDataStore,
    viewModel: ZonesSettingsViewModel,
    holder: ZoneCalculatorStateHolder,
    ftp: Int,
    cutoffs: List<Int>,
    onDismiss: () -> Unit
) {
    scope.launch(Dispatchers.IO) {
        try {
            ZoneValidator.validatePowerZoneStack(cutoffs)
            AthleteMetricsRepository.getInstance(context).addEntry(
                metricType = AthleteMetricType.FTP_WATTS,
                value = ftp.toDouble()
            )
            dataStore.saveCalculatedPowerZones(ftp, cutoffs)
            viewModel.saveRecalculatedZonesSnapshot(ZoneType.PWR_BIKE, cutoffs)
            withContext(Dispatchers.Main) {
                holder.onSaveCompleted()
                onDismiss()
            }
            viewModel.reloadProfileFromDataStore(ZoneType.PWR_BIKE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            withContext(Dispatchers.Main) { holder.onSaveFailed() }
        } catch (_: IllegalStateException) {
            withContext(Dispatchers.Main) { holder.onSaveFailed() }
        }
    }
}

@Suppress("LongParameterList")
private fun saveCalculatedHeartRateZones(
    scope: CoroutineScope,
    context: Context,
    dataStore: SettingsDataStore,
    viewModel: ZonesSettingsViewModel,
    holder: ZoneCalculatorStateHolder,
    zType: ZoneType,
    hrMax: Int,
    hrRest: Int?,
    method: String,
    cutoffs: List<Int>,
    onDismiss: () -> Unit
) {
    scope.launch(Dispatchers.IO) {
        try {
            require(ZoneValidator.validateHrBaselines(hrMax, hrRest) is ValidationResult.Valid) {
                "Invalid HR baselines: hrMax=$hrMax, hrRest=$hrRest"
            }
            ZoneValidator.validateHeartRateZoneStack(cutoffs)
            val metricsRepo = AthleteMetricsRepository.getInstance(context)
            val hrMaxMetric = if (zType == ZoneType.HR_RUN) {
                AthleteMetricType.HR_MAX_RUN_BPM
            } else {
                AthleteMetricType.HR_MAX_BIKE_BPM
            }
            if (hrMaxMetric.isValidMetricValue(hrMax.toDouble())) {
                metricsRepo.addEntry(metricType = hrMaxMetric, value = hrMax.toDouble())
            }
            if (hrRest != null && hrRest > 0) {
                metricsRepo.addEntry(metricType = AthleteMetricType.HR_REST_BPM, value = hrRest.toDouble())
            }
            dataStore.saveCalculatedHeartRateZones(zType, hrMax, hrRest, method, cutoffs)
            viewModel.saveRecalculatedZonesSnapshot(zType, cutoffs)
            withContext(Dispatchers.Main) {
                holder.onSaveCompleted()
                onDismiss()
            }
            viewModel.reloadProfileFromDataStore(zType)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            withContext(Dispatchers.Main) { holder.onSaveFailed() }
        } catch (_: IllegalStateException) {
            withContext(Dispatchers.Main) { holder.onSaveFailed() }
        }
    }
}

@Preview(name = "WPrimeZoneDisplaySection Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun WPrimeZoneDisplaySectionLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            WPrimeZoneDisplaySection(
                displayOptions = ZoneDisplayOptions(),
                onUpdateDisplayOptions = {},
                onApplyToAll = {}
            )
        }
    }
}

@Preview(name = "WPrimeZoneDisplaySection Dark AMOLED", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WPrimeZoneDisplaySectionDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            WPrimeZoneDisplaySection(
                displayOptions = ZoneDisplayOptions(showTextColor = true),
                onUpdateDisplayOptions = {},
                onApplyToAll = {}
            )
        }
    }
}
