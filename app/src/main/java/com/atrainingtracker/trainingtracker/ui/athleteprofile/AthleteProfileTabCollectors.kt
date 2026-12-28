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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvReadinessTrendCard
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.dialogs.PowerHrDynamicsInfoDialog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private data class MmpAthleteBaseline(
    val latestWeightKg: Double? = null,
    val enableCriticalPowerModel: Boolean = false,
    val cpWatts: Double? = null,
    val wPrimeKj: Double? = null
)

/**
 * Isolated per-tab collector pages for [AthleteProfileScreen] (`REQ-UI-2825.1`) so each tab
 * subscribes strictly to its own [kotlinx.coroutines.flow.StateFlow] without collecting
 * monolithic [AthleteProfileUiState] at screen root.
 */
@Composable
internal fun PmcTabCollectorPage(
    viewModel: AthleteProfileViewModel,
    navBarBottomPadding: Dp
) {
    val pmcState by viewModel.pmcUiState.collectAsState()
    CompositionLocalProvider(
        LocalPmcChartCallbacks provides PmcChartCallbacks(
            showChronic28dOverlay = pmcState.showChronic28dOverlay,
            onToggleChronic28dOverlay = viewModel::setPmcChronic28dOverlayEnabled
        )
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + navBarBottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                PerformanceManagementChartCard(
                    pmcSummary = pmcState.pmcSummary,
                    pmcPlotPoints = pmcState.pmcPlotPoints,
                    selectedPmcTimeRange = pmcState.selectedPmcTimeRange,
                    onSelectPmcTimeRange = viewModel::selectPmcTimeRange
                )
            }
        }
    }
}

@Composable
internal fun HrvTabCollectorPage(
    viewModel: AthleteProfileViewModel,
    onNavigateToMorningHrv: (() -> Unit)?,
    navBarBottomPadding: Dp
) {
    val hrvState by viewModel.hrvUiState.collectAsState()
    var editingHrvEntry by remember { mutableStateOf<HrvReadinessEntry?>(null) }
    var deletingHrvEntry by remember { mutableStateOf<HrvReadinessEntry?>(null) }

    CompositionLocalProvider(
        LocalHrvHistoryCallbacks provides HrvHistoryCallbacks(
            onUpdateHrvReadingWellness = viewModel::updateHrvEntryWellness,
            onToggleHrvRestingHr = viewModel::toggleHrvRestingHr
        )
    ) {
        HrvTabPageContent(
            hrvState = hrvState,
            onSelectHrvPosture = viewModel::selectHrvPosture,
            onSelectHrvMetricMode = viewModel::selectHrvMetricMode,
            onToggleHrvTrainingLoad = viewModel::toggleHrvTrainingLoad,
            onNavigateToMorningHrv = onNavigateToMorningHrv,
            onEditHrvEntry = { editingHrvEntry = it },
            onDeleteHrvEntry = { deletingHrvEntry = it },
            navBarBottomPadding = navBarBottomPadding
        )
    }

    editingHrvEntry?.let { entry ->
        MorningHrvHistoryEditDialog(
            entry = entry,
            config = hrvState.morningCheckEditConfig,
            onDismiss = { editingHrvEntry = null },
            onSave = { updated ->
                viewModel.updateHrvEntryWellness(updated)
                editingHrvEntry = null
            }
        )
    }

    deletingHrvEntry?.let { entry ->
        DeleteConfirmationDialog(
            title = stringResource(R.string.hrv_delete_entry_title),
            message = stringResource(R.string.hrv_delete_entry_confirm),
            onConfirm = {
                viewModel.deleteHrvReading(entry.id)
                deletingHrvEntry = null
            },
            onDismiss = { deletingHrvEntry = null }
        )
    }
}

@Composable
internal fun WellnessTabCollectorPage(
    viewModel: AthleteProfileViewModel,
    onNavigateToMorningWellness: (() -> Unit)?,
    navBarBottomPadding: Dp
) {
    val wellnessState by viewModel.wellnessUiState.collectAsState()
    MorningWellnessTabContent(
        series = wellnessState.wellnessTrendSeries,
        hasAnyWellnessEntries = wellnessState.hasAnyWellnessEntries,
        selectedTimeRange = wellnessState.selectedWellnessTimeRange,
        onSelectTimeRange = viewModel::selectWellnessTimeRange,
        onNavigateToMorningWellness = onNavigateToMorningWellness,
        navBarBottomPadding = navBarBottomPadding
    )
}

@Composable
internal fun BodyTabCollectorPage(
    viewModel: AthleteProfileViewModel,
    onNavigateToZones: ((Int) -> Unit)?,
    navBarBottomPadding: Dp
) {
    val bodyState by viewModel.bodyUiState.collectAsState()
    var showAddDialogForMetric by remember { mutableStateOf<AthleteMetricType?>(null) }
    var editingEntry by remember { mutableStateOf<AthleteMetricEntry?>(null) }
    var deletingEntry by remember { mutableStateOf<AthleteMetricEntry?>(null) }

    BodyTabPageContent(
        bodyState = bodyState,
        onSelectPlotMetric = viewModel::selectPlotMetric,
        onSelectTimeRange = viewModel::selectBodyTimeRange,
        onSelectHistoryFilter = viewModel::selectHistoryFilter,
        onAddMetricClick = { showAddDialogForMetric = it },
        onEditEntryClick = { editingEntry = it },
        onDeleteEntryClick = { deletingEntry = it },
        onNavigateToZones = onNavigateToZones,
        navBarBottomPadding = navBarBottomPadding
    )

    BodyEntryDialogsHost(
        bodyState = bodyState,
        showAddDialogForMetric = showAddDialogForMetric,
        editingEntry = editingEntry,
        deletingEntry = deletingEntry,
        onDismissAdd = { showAddDialogForMetric = null },
        onDismissEdit = { editingEntry = null },
        onDismissDelete = { deletingEntry = null },
        onAddEntry = viewModel::addEntry,
        onUpdateEntry = viewModel::updateEntry,
        onDeleteEntry = viewModel::deleteEntry
    )
}

@Composable
internal fun AddWeightHeaderDialogHost(
    viewModel: AthleteProfileViewModel,
    onDismiss: () -> Unit
) {
    val bodyState by viewModel.bodyUiState.collectAsState()
    val anchoredInitialTimestampMs = remember { System.currentTimeMillis() }
    AthleteMetricEntryDialog(
        isEditMode = false,
        initialMetricType = AthleteMetricType.WEIGHT_KG,
        initialCanonicalValue = bodyState.latestWeightEntry?.value,
        initialTimestampMs = anchoredInitialTimestampMs,
        isImperial = bodyState.isImperial,
        enableCriticalPowerModel = bodyState.enableCriticalPowerModel,
        onDismiss = onDismiss,
        onSave = { metricType, canonicalValue, timestampMs ->
            viewModel.addEntry(metricType, canonicalValue, timestampMs)
            onDismiss()
        }
    )
}

@Composable
internal fun MmpTabCollectorPage(
    viewModel: AthleteProfileViewModel,
    onNavigateToWorkoutDetail: ((Long) -> Unit)?,
    navBarBottomPadding: Dp
) {
    val mmpState by viewModel.mmpUiState.collectAsState()
    val baselineFlow = remember(viewModel) {
        viewModel.bodyUiState
            .map { body ->
                MmpAthleteBaseline(
                    latestWeightKg = body.latestWeightEntry?.value,
                    enableCriticalPowerModel = body.enableCriticalPowerModel,
                    cpWatts = body.latestCpEntry?.value,
                    wPrimeKj = body.latestWPrimeEntry?.value
                )
            }
            .distinctUntilChanged()
    }
    val baseline by baselineFlow.collectAsState(initial = MmpAthleteBaseline())

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = 16.dp + navBarBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "athlete_mmp_curve_card") {
            AthleteMmpCurveCard(
                selectedWindow = mmpState.selectedMmpTimeWindow,
                selectedBenchmarks = mmpState.selectedMmpBenchmarks,
                allTimeBenchmarks = mmpState.allTimeMmpBenchmarks,
                athleteWeightKg = baseline.latestWeightKg,
                enableCriticalPowerModel = baseline.enableCriticalPowerModel,
                cpWatts = baseline.cpWatts,
                wPrimeKj = baseline.wPrimeKj,
                onSelectWindow = viewModel::selectMmpTimeWindow,
                onBenchmarkClick = { workoutId -> onNavigateToWorkoutDetail?.invoke(workoutId) },
                densityGrid = mmpState.selectedMmpDensityGrid,
                showDensityHeatmap = mmpState.showMmpDensityHeatmap,
                onShowDensityHeatmapChange = viewModel::setMmpDensityHeatmapEnabled
            )
        }
    }
}

@Composable
internal fun CardioPowerTabCollectorPage(
    viewModel: AthleteProfileViewModel,
    navBarBottomPadding: Dp
) {
    val cardioState by viewModel.cardioUiState.collectAsState()
    var showCardioInfoDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = 16.dp + navBarBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            CardioPowerTrendsCard(
                points = cardioState.cardioTrendPoints,
                rollingPoints = cardioState.cardioTrendRollingPoints,
                selectedMetric = cardioState.selectedCardioTrendMetric,
                selectedTimeRange = cardioState.selectedCardioTimeRange,
                yDomain = cardioState.cardioTrendYDomain,
                onSelectMetric = viewModel::selectCardioTrendMetric,
                onSelectTimeRange = viewModel::selectCardioTimeRange,
                onInfoClick = { showCardioInfoDialog = true }
            )
        }
    }

    if (showCardioInfoDialog) {
        PowerHrDynamicsInfoDialog(
            onDismissRequest = { showCardioInfoDialog = false }
        )
    }
}

@Composable
internal fun BodyEntryDialogsHost(
    bodyState: AthleteBodyTabUiState,
    showAddDialogForMetric: AthleteMetricType?,
    editingEntry: AthleteMetricEntry?,
    deletingEntry: AthleteMetricEntry?,
    onDismissAdd: () -> Unit,
    onDismissEdit: () -> Unit,
    onDismissDelete: () -> Unit,
    onAddEntry: (AthleteMetricType, Double, Long) -> Unit,
    onUpdateEntry: (Long, AthleteMetricType, Double, Long) -> Unit,
    onDeleteEntry: (Long, AthleteMetricType) -> Unit
) {
    showAddDialogForMetric?.let { initialMetric ->
        val anchoredInitialTimestampMs = remember(initialMetric) { System.currentTimeMillis() }
        val defaultVal = resolveDefaultMetricValue(bodyState, initialMetric)
        AthleteMetricEntryDialog(
            isEditMode = false,
            initialMetricType = initialMetric,
            initialCanonicalValue = defaultVal,
            initialTimestampMs = anchoredInitialTimestampMs,
            isImperial = bodyState.isImperial,
            enableCriticalPowerModel = bodyState.enableCriticalPowerModel,
            onDismiss = onDismissAdd,
            onSave = { metricType, canonicalValue, timestampMs ->
                onAddEntry(metricType, canonicalValue, timestampMs)
                onDismissAdd()
            }
        )
    }

    editingEntry?.let { entry ->
        AthleteMetricEntryDialog(
            isEditMode = true,
            initialMetricType = entry.metricType,
            initialCanonicalValue = entry.value,
            initialTimestampMs = entry.timestampMs,
            isImperial = bodyState.isImperial,
            enableCriticalPowerModel = bodyState.enableCriticalPowerModel,
            onDismiss = onDismissEdit,
            onSave = { metricType, canonicalValue, timestampMs ->
                onUpdateEntry(entry.id, metricType, canonicalValue, timestampMs)
                onDismissEdit()
            }
        )
    }

    deletingEntry?.let { entry ->
        val metricLabel = metricDisplayName(entry.metricType)
        val formattedVal = formatEntryValueWithUnit(entry, bodyState.isImperial)
        val formattedDate = AthleteMetricsPlotMath.formatMediumDate(entry.timestampMs)

        DeleteConfirmationDialog(
            title = stringResource(R.string.athlete_profile_delete_title),
            message = stringResource(
                R.string.athlete_profile_delete_message,
                metricLabel,
                formattedVal,
                formattedDate
            ),
            onConfirm = {
                onDeleteEntry(entry.id, entry.metricType)
                onDismissDelete()
            },
            onDismiss = onDismissDelete
        )
    }
}

@Composable
internal fun HrvTabPageContent(
    hrvState: AthleteHrvTabUiState,
    onSelectHrvPosture: (HrvPosture) -> Unit,
    onSelectHrvMetricMode: (HrvTrendMetricMode) -> Unit,
    onToggleHrvTrainingLoad: (Boolean) -> Unit,
    onNavigateToMorningHrv: (() -> Unit)?,
    onEditHrvEntry: (HrvReadinessEntry) -> Unit,
    onDeleteHrvEntry: (HrvReadinessEntry) -> Unit,
    navBarBottomPadding: Dp
) {
    val sortedHrvHistory = remember(hrvState.hrvReadinessEntries) {
        val entries = hrvState.hrvReadinessEntries
        val alreadySorted = (1 until entries.size).all { i ->
            val prev = entries[i - 1]
            val curr = entries[i]
            prev.timestampMs > curr.timestampMs || (prev.timestampMs == curr.timestampMs && prev.id >= curr.id)
        }
        if (alreadySorted) entries else sortHrvHistoryNewestFirst(entries)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = 16.dp + navBarBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { HrvMeasureMorningButton(onClick = { onNavigateToMorningHrv?.invoke() }) }

        if (!hrvState.hasHrvReadings) {
            item { HrvEmptyOnboardingCard() }
        } else {
            item {
                val hrvCallbacks = LocalHrvHistoryCallbacks.current
                HrvReadinessTrendCard(
                    series = hrvState.hrvTrendSeries,
                    selectedPosture = hrvState.selectedHrvPosture,
                    onSelectPosture = onSelectHrvPosture,
                    metricMode = hrvState.selectedHrvMetricMode,
                    onSelectMetricMode = onSelectHrvMetricMode,
                    showTrainingLoad = hrvState.showHrvTrainingLoad,
                    onToggleTrainingLoad = onToggleHrvTrainingLoad,
                    showRestingHr = hrvState.showHrvRestingHr,
                    onToggleRestingHr = hrvCallbacks.onToggleHrvRestingHr
                )
            }

            item {
                Text(
                    text = stringResource(R.string.hrv_history_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            items(
                items = sortedHrvHistory,
                key = { it.id }
            ) { entry ->
                HrvHistoryEntryRow(
                    entry = entry,
                    onClick = { onEditHrvEntry(entry) },
                    onDeleteClick = { onDeleteHrvEntry(entry) }
                )
            }
        }
    }
}

@Composable
private fun HrvMeasureMorningButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.hrv_measure_morning_cta),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HrvEmptyOnboardingCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.hrv_empty_onboarding_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.hrv_empty_onboarding_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun resolveDefaultMetricValue(
    bodyState: AthleteBodyTabUiState,
    metric: AthleteMetricType
): Double? = when (metric) {
    AthleteMetricType.WEIGHT_KG -> bodyState.latestWeightEntry?.value
    AthleteMetricType.HR_REST_BPM -> bodyState.latestHrRestEntry?.value
    AthleteMetricType.FTP_WATTS -> bodyState.latestFtpEntry?.value
    AthleteMetricType.CP_WATTS -> bodyState.latestCpEntry?.value ?: bodyState.latestFtpEntry?.value
    AthleteMetricType.W_PRIME_KJ ->
        bodyState.latestWPrimeEntry?.value ?: SettingsDataStore.DEFAULT_W_PRIME_KJ.toDouble()
    AthleteMetricType.HR_MAX_RUN_BPM,
    AthleteMetricType.HR_MAX_BIKE_BPM,
    AthleteMetricType.LTHR_RUN_BPM,
    AthleteMetricType.LTHR_BIKE_BPM,
    AthleteMetricType.LT1_HR_RUN_BPM,
    AthleteMetricType.LT1_HR_BIKE_BPM,
    AthleteMetricType.LT1_PWR_BIKE_WATTS ->
        bodyState.filteredHistory.firstOrNull { it.metricType == metric }?.value
}
