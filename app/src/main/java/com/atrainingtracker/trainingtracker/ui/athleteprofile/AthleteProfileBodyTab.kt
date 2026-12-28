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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore

private const val ZONES_TAB_HR_RUN = 0
private const val ZONES_TAB_HR_BIKE = 1
private const val ZONES_TAB_POWER_BIKE = 2
private const val PILL_WEIGHT_MIN = 3
private const val PILL_WEIGHT_MAX = 9
private const val UNSELECTED_BORDER_ALPHA = 0.5f
private const val SELECTED_CARD_ALPHA = 0.25f
private const val SELECTED_PILL_ALPHA = 0.18f
private const val METRIC_CHART_HEIGHT_DP = 190
private const val PILL_MIN_HEIGHT_DP = 34
private const val TOUCH_TARGET_MIN_DP = 48
private const val CARD_CORNER_DP = 12
private const val PILL_CORNER_DP = 8
private const val EMPTY_HISTORY_PADDING_DP = 24

@Composable
internal fun BodyTabPageContent(
    bodyState: AthleteBodyTabUiState,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onSelectTimeRange: (MetricsTimeRange) -> Unit,
    onSelectHistoryFilter: (AthleteMetricType?) -> Unit,
    onAddMetricClick: (AthleteMetricType) -> Unit,
    onEditEntryClick: (AthleteMetricEntry) -> Unit,
    onDeleteEntryClick: (AthleteMetricEntry) -> Unit,
    onNavigateToZones: ((Int) -> Unit)?,
    navBarBottomPadding: Dp
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("body_thresholds_list"),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = 16.dp + navBarBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            BodySummaryCardsBlock(
                bodyState = bodyState,
                onSelectPlotMetric = onSelectPlotMetric,
                onAddMetricClick = onAddMetricClick,
                onNavigateToZones = onNavigateToZones
            )
        }
        item {
            BodyMetricTrendCard(
                bodyState = bodyState,
                onSelectPlotMetric = onSelectPlotMetric,
                onSelectTimeRange = onSelectTimeRange
            )
        }
        item {
            BodyHistoryFilterHeader(
                bodyState = bodyState,
                onSelectHistoryFilter = onSelectHistoryFilter
            )
        }
        if (bodyState.filteredHistory.isEmpty()) {
            item { BodyEmptyHistoryCard() }
        } else {
            items(items = bodyState.filteredHistory, key = { it.id }) { entry ->
                HistoryEntryRow(
                    entry = entry,
                    isImperial = bodyState.isImperial,
                    onEditClick = { onEditEntryClick(entry) },
                    onDeleteClick = { onDeleteEntryClick(entry) }
                )
            }
        }
    }
}

@Composable
private fun BodySummaryCardsBlock(
    bodyState: AthleteBodyTabUiState,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onAddMetricClick: (AthleteMetricType) -> Unit,
    onNavigateToZones: ((Int) -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BodyWeightAndRestingHrRow(bodyState, onSelectPlotMetric, onAddMetricClick, onNavigateToZones)
        BodyHrThresholdSummaryRows(bodyState, onSelectPlotMetric, onNavigateToZones)
        BodyFtpAndWPerKgRow(bodyState, onSelectPlotMetric, onNavigateToZones)
        if (bodyState.enableCriticalPowerModel) {
            BodyCpAndWPrimeRow(bodyState, onSelectPlotMetric, onNavigateToZones)
        }
        if (onNavigateToZones != null) {
            OutlinedButton(
                onClick = { onNavigateToZones(resolveZonesTabForPlotMetric(bodyState.selectedPlotMetric)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("athlete_profile_edit_in_zones_cta")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.athlete_profile_edit_in_zones),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BodyWeightAndRestingHrRow(
    bodyState: AthleteBodyTabUiState,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onAddMetricClick: (AthleteMetricType) -> Unit,
    onNavigateToZones: ((Int) -> Unit)?
) {
    val unconfigured = stringResource(R.string.athlete_weight_unconfigured)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val weightText = bodyState.latestWeightEntry?.let {
            val formatted = AthleteMetricsPlotMath.formatWeightValue(it.value, bodyState.isImperial)
            "$formatted ${AthleteMetricsPlotMath.weightUnitLabel(bodyState.isImperial)}"
        } ?: unconfigured
        MetricSummaryCard(
            title = stringResource(R.string.athlete_profile_metric_weight),
            valueText = weightText,
            dateText = formatEntryMediumDate(bodyState.latestWeightEntry),
            isSelected = bodyState.selectedPlotMetric == PlotMetricType.WEIGHT,
            onCardClick = { onSelectPlotMetric(PlotMetricType.WEIGHT) },
            onAddClick = { onAddMetricClick(AthleteMetricType.WEIGHT_KG) },
            modifier = Modifier.weight(1f).testTag("summary_card_weight")
        )
        val hrRestText = formatBpmOrUnconfigured(
            entry = bodyState.latestHrRestEntry,
            bpmUnit = stringResource(R.string.hrv_readiness_rhr_axis_unit),
            unconfigured = unconfigured
        )
        MetricSummaryCard(
            title = stringResource(R.string.athlete_profile_metric_hr_rest),
            valueText = hrRestText,
            dateText = formatEntryMediumDate(bodyState.latestHrRestEntry),
            isSelected = bodyState.selectedPlotMetric == PlotMetricType.HR_REST,
            onCardClick = { onSelectPlotMetric(PlotMetricType.HR_REST) },
            onAddClick = null,
            onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(ZONES_TAB_HR_RUN) } },
            modifier = Modifier.weight(1f).testTag("summary_card_hr_rest")
        )
    }
}

@Composable
private fun BodyHrThresholdSummaryRows(
    bodyState: AthleteBodyTabUiState,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onNavigateToZones: ((Int) -> Unit)?
) {
    val bpmUnit = stringResource(R.string.hrv_readiness_rhr_axis_unit)
    val unconfigured = stringResource(R.string.athlete_weight_unconfigured)
    if (bodyState.latestHrMaxRunEntry != null || bodyState.latestHrMaxBikeEntry != null) {
        PairedBpmSummaryRow(
            leftTitle = stringResource(R.string.athlete_profile_metric_hr_max_run),
            leftEntry = bodyState.latestHrMaxRunEntry,
            leftMetric = PlotMetricType.HR_MAX_RUN,
            leftTag = "summary_card_hr_max_run",
            rightTitle = stringResource(R.string.athlete_profile_metric_hr_max_bike),
            rightEntry = bodyState.latestHrMaxBikeEntry,
            rightMetric = PlotMetricType.HR_MAX_BIKE,
            rightTag = "summary_card_hr_max_bike",
            selectedMetric = bodyState.selectedPlotMetric,
            bpmUnit = bpmUnit,
            unconfigured = unconfigured,
            onSelectPlotMetric = onSelectPlotMetric,
            onNavigateToZones = onNavigateToZones
        )
    }
    if (bodyState.latestLthrRunEntry != null || bodyState.latestLthrBikeEntry != null) {
        PairedBpmSummaryRow(
            leftTitle = stringResource(R.string.athlete_profile_metric_lthr_run),
            leftEntry = bodyState.latestLthrRunEntry,
            leftMetric = PlotMetricType.LTHR_RUN,
            leftTag = "summary_card_lthr_run",
            rightTitle = stringResource(R.string.athlete_profile_metric_lthr_bike),
            rightEntry = bodyState.latestLthrBikeEntry,
            rightMetric = PlotMetricType.LTHR_BIKE,
            rightTag = "summary_card_lthr_bike",
            selectedMetric = bodyState.selectedPlotMetric,
            bpmUnit = bpmUnit,
            unconfigured = unconfigured,
            onSelectPlotMetric = onSelectPlotMetric,
            onNavigateToZones = onNavigateToZones
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun PairedBpmSummaryRow(
    leftTitle: String,
    leftEntry: AthleteMetricEntry?,
    leftMetric: PlotMetricType,
    leftTag: String,
    rightTitle: String,
    rightEntry: AthleteMetricEntry?,
    rightMetric: PlotMetricType,
    rightTag: String,
    selectedMetric: PlotMetricType,
    bpmUnit: String,
    unconfigured: String,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onNavigateToZones: ((Int) -> Unit)?
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricSummaryCard(
            title = leftTitle,
            valueText = formatBpmOrUnconfigured(leftEntry, bpmUnit, unconfigured),
            dateText = formatEntryMediumDate(leftEntry),
            isSelected = selectedMetric == leftMetric,
            onCardClick = { onSelectPlotMetric(leftMetric) },
            onAddClick = null,
            onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(ZONES_TAB_HR_RUN) } },
            modifier = Modifier.weight(1f).testTag(leftTag)
        )
        MetricSummaryCard(
            title = rightTitle,
            valueText = formatBpmOrUnconfigured(rightEntry, bpmUnit, unconfigured),
            dateText = formatEntryMediumDate(rightEntry),
            isSelected = selectedMetric == rightMetric,
            onCardClick = { onSelectPlotMetric(rightMetric) },
            onAddClick = null,
            onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(ZONES_TAB_HR_BIKE) } },
            modifier = Modifier.weight(1f).testTag(rightTag)
        )
    }
}

private fun formatEntryMediumDate(entry: AthleteMetricEntry?): String =
    entry?.let { AthleteMetricsPlotMath.formatMediumDate(it.timestampMs) }.orEmpty()

@Composable
private fun formatBpmOrUnconfigured(
    entry: AthleteMetricEntry?,
    bpmUnit: String,
    unconfigured: String
): String = entry?.let {
    stringResource(
        R.string.athlete_profile_value_with_unit_fmt,
        AthleteMetricsPlotMath.formatHrRestValue(it.value),
        bpmUnit
    )
} ?: unconfigured

@Composable
private fun BodyFtpAndWPerKgRow(
    bodyState: AthleteBodyTabUiState,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onNavigateToZones: ((Int) -> Unit)?
) {
    val unconfigured = stringResource(R.string.athlete_weight_unconfigured)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val ftpText = bodyState.latestFtpEntry?.let {
            stringResource(
                R.string.athlete_profile_value_with_unit_fmt,
                AthleteMetricsPlotMath.formatFtpValue(it.value),
                stringResource(R.string.unit_watt)
            )
        } ?: unconfigured
        MetricSummaryCard(
            title = stringResource(R.string.athlete_profile_metric_ftp),
            valueText = ftpText,
            dateText = formatEntryMediumDate(bodyState.latestFtpEntry),
            isSelected = bodyState.selectedPlotMetric == PlotMetricType.FTP,
            onCardClick = { onSelectPlotMetric(PlotMetricType.FTP) },
            onAddClick = null,
            onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(ZONES_TAB_POWER_BIKE) } },
            modifier = Modifier.weight(1f).testTag("summary_card_ftp")
        )
        val wPerKgText = bodyState.currentPowerToWeight?.let {
            stringResource(
                R.string.athlete_profile_w_per_kg_value_fmt,
                AthleteMetricsPlotMath.formatPowerToWeightValue(it)
            )
        } ?: unconfigured
        val wPerKgDate = bodyState.latestPowerToWeightTimestampMs?.let {
            AthleteMetricsPlotMath.formatMediumDate(it)
        }.orEmpty()
        MetricSummaryCard(
            title = stringResource(R.string.athlete_profile_metric_w_per_kg),
            valueText = wPerKgText,
            dateText = wPerKgDate,
            isSelected = bodyState.selectedPlotMetric == PlotMetricType.POWER_TO_WEIGHT,
            onCardClick = { onSelectPlotMetric(PlotMetricType.POWER_TO_WEIGHT) },
            onAddClick = null,
            modifier = Modifier.weight(1f).testTag("summary_card_w_per_kg")
        )
    }
}

@Composable
private fun BodyCpAndWPrimeRow(
    bodyState: AthleteBodyTabUiState,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onNavigateToZones: ((Int) -> Unit)?
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val effectiveCpEntry = bodyState.latestCpEntry ?: bodyState.latestFtpEntry
        val cpText = effectiveCpEntry?.let {
            stringResource(
                R.string.athlete_profile_value_with_unit_fmt,
                AthleteMetricsPlotMath.formatCpValue(it.value),
                stringResource(R.string.unit_watt)
            )
        } ?: stringResource(R.string.athlete_weight_unconfigured)
        MetricSummaryCard(
            title = stringResource(R.string.athlete_profile_metric_cp),
            valueText = cpText,
            dateText = formatEntryMediumDate(bodyState.latestCpEntry),
            isSelected = bodyState.selectedPlotMetric == PlotMetricType.CP,
            onCardClick = { onSelectPlotMetric(PlotMetricType.CP) },
            onAddClick = null,
            onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(ZONES_TAB_POWER_BIKE) } },
            modifier = Modifier.weight(1f).testTag("summary_card_cp")
        )
        val wPrimeFormatted = AthleteMetricsPlotMath.formatWPrimeValue(
            bodyState.latestWPrimeEntry?.value ?: SettingsDataStore.DEFAULT_W_PRIME_KJ.toDouble()
        )
        val wPrimeText = stringResource(
            R.string.athlete_profile_value_with_unit_fmt,
            wPrimeFormatted,
            stringResource(R.string.athlete_profile_unit_kj)
        )
        MetricSummaryCard(
            title = stringResource(R.string.athlete_profile_metric_w_prime),
            valueText = wPrimeText,
            dateText = formatEntryMediumDate(bodyState.latestWPrimeEntry),
            isSelected = bodyState.selectedPlotMetric == PlotMetricType.W_PRIME,
            onCardClick = { onSelectPlotMetric(PlotMetricType.W_PRIME) },
            onAddClick = null,
            onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(ZONES_TAB_POWER_BIKE) } },
            modifier = Modifier.weight(1f).testTag("summary_card_w_prime")
        )
    }
}

@Composable
private fun BodyMetricTrendCard(
    bodyState: AthleteBodyTabUiState,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onSelectTimeRange: (MetricsTimeRange) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CARD_CORNER_DP.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.athlete_profile_chart_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                resolveVisiblePlotMetrics(bodyState.enableCriticalPowerModel).forEach { type ->
                    val label = plotMetricLabel(type)
                    CompactSelectorPill(
                        label = label,
                        selected = bodyState.selectedPlotMetric == type,
                        onClick = { onSelectPlotMetric(type) },
                        modifier = Modifier
                            .weight(label.length.coerceIn(PILL_WEIGHT_MIN, PILL_WEIGHT_MAX).toFloat())
                            .testTag("progression_chip_${type.name}")
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val rangeOptions = listOf(
                    MetricsTimeRange.ONE_MONTH to stringResource(R.string.athlete_profile_range_1m),
                    MetricsTimeRange.THREE_MONTHS to stringResource(R.string.athlete_profile_range_3m),
                    MetricsTimeRange.SIX_MONTHS to stringResource(R.string.athlete_profile_range_6m),
                    MetricsTimeRange.ONE_YEAR to stringResource(R.string.athlete_profile_range_1y),
                    MetricsTimeRange.ALL to stringResource(R.string.athlete_profile_range_all)
                )
                rangeOptions.forEach { (range, label) ->
                    CompactSelectorPill(
                        label = label,
                        selected = bodyState.selectedTimeRange == range,
                        onClick = { onSelectTimeRange(range) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            AthleteMetricTimeSeriesChart(
                points = bodyState.plotPoints,
                metricType = bodyState.selectedPlotMetric,
                isImperial = bodyState.isImperial,
                modifier = Modifier.fillMaxWidth().height(METRIC_CHART_HEIGHT_DP.dp)
            )
        }
    }
}

@Composable
private fun plotMetricLabel(type: PlotMetricType): String = when (type) {
    PlotMetricType.WEIGHT -> stringResource(R.string.athlete_profile_metric_weight)
    PlotMetricType.HR_REST -> stringResource(R.string.athlete_profile_metric_hr_rest)
    PlotMetricType.HR_MAX_RUN -> stringResource(R.string.athlete_profile_metric_hr_max_run)
    PlotMetricType.HR_MAX_BIKE -> stringResource(R.string.athlete_profile_metric_hr_max_bike)
    PlotMetricType.LTHR_RUN -> stringResource(R.string.athlete_profile_metric_lthr_run)
    PlotMetricType.LTHR_BIKE -> stringResource(R.string.athlete_profile_metric_lthr_bike)
    PlotMetricType.FTP -> stringResource(R.string.athlete_profile_metric_ftp)
    PlotMetricType.POWER_TO_WEIGHT -> stringResource(R.string.athlete_profile_metric_w_per_kg)
    PlotMetricType.CP -> stringResource(R.string.athlete_profile_metric_cp)
    PlotMetricType.W_PRIME -> stringResource(R.string.athlete_profile_metric_w_prime)
}

@Composable
private fun BodyHistoryFilterHeader(
    bodyState: AthleteBodyTabUiState,
    onSelectHistoryFilter: (AthleteMetricType?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.athlete_profile_history_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val filterOptions = buildList<Pair<AthleteMetricType?, String>> {
                add(null to stringResource(R.string.athlete_profile_filter_all))
                add(AthleteMetricType.WEIGHT_KG to stringResource(R.string.athlete_profile_metric_weight))
                add(AthleteMetricType.HR_REST_BPM to stringResource(R.string.athlete_profile_metric_hr_rest))
                add(AthleteMetricType.FTP_WATTS to stringResource(R.string.athlete_profile_metric_ftp))
                if (bodyState.enableCriticalPowerModel) {
                    add(AthleteMetricType.CP_WATTS to stringResource(R.string.athlete_profile_metric_cp))
                    add(AthleteMetricType.W_PRIME_KJ to stringResource(R.string.athlete_profile_metric_w_prime))
                }
            }
            filterOptions.forEach { (filterType, label) ->
                CompactSelectorPill(
                    label = label,
                    selected = bodyState.historyFilterMetric == filterType,
                    onClick = { onSelectHistoryFilter(filterType) },
                    modifier = Modifier.weight(label.length.coerceIn(PILL_WEIGHT_MIN, PILL_WEIGHT_MAX).toFloat())
                )
            }
        }
    }
}

@Composable
private fun BodyEmptyHistoryCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CARD_CORNER_DP.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(EMPTY_HISTORY_PADDING_DP.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.athlete_profile_empty_history),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MetricSummaryCard(
    title: String,
    valueText: String,
    dateText: String,
    isSelected: Boolean,
    onCardClick: () -> Unit,
    onAddClick: (() -> Unit)?,
    onEditInZonesClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = UNSELECTED_BORDER_ALPHA)
    }

    Card(
        modifier = modifier.clickable(onClick = onCardClick),
        shape = RoundedCornerShape(CARD_CORNER_DP.dp),
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = SELECTED_CARD_ALPHA)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MetricSummaryCardHeader(
                title = title,
                onAddClick = onAddClick,
                onEditInZonesClick = onEditInZonesClick
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = dateText.ifEmpty { " " },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MetricSummaryCardHeader(
    title: String,
    onAddClick: (() -> Unit)?,
    onEditInZonesClick: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET_MIN_DP.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onAddClick != null) {
            IconButton(onClick = onAddClick, modifier = Modifier.size(TOUCH_TARGET_MIN_DP.dp)) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.athlete_profile_add_entry),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else if (onEditInZonesClick != null) {
            IconButton(onClick = onEditInZonesClick, modifier = Modifier.size(TOUCH_TARGET_MIN_DP.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = stringResource(R.string.athlete_profile_edit_in_zones),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Compact bordered selector pill preventing multi-line text wrapping (`REQ-UI-391.5` / Rule 38).
 */
@Composable
fun CompactSelectorPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outlineVariant

    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.heightIn(min = PILL_MIN_HEIGHT_DP.dp),
        shape = RoundedCornerShape(PILL_CORNER_DP.dp),
        color = if (selected) primary.copy(alpha = SELECTED_PILL_ALPHA) else Color.Transparent,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) primary else outline
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HistoryEntryRow(
    entry: AthleteMetricEntry,
    isImperial: Boolean,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CARD_CORNER_DP.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatEntryValueWithUnit(entry, isImperial),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val dateText = AthleteMetricsPlotMath.formatMediumDate(entry.timestampMs)
                Text(
                    text = "${metricDisplayName(entry.metricType)} • $dateText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onEditClick) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.athlete_weight_edit),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.athlete_weight_clear),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
internal fun metricDisplayName(metricType: AthleteMetricType): String = when (metricType) {
    AthleteMetricType.WEIGHT_KG -> stringResource(R.string.athlete_profile_metric_weight)
    AthleteMetricType.HR_REST_BPM -> stringResource(R.string.athlete_profile_metric_hr_rest)
    AthleteMetricType.FTP_WATTS -> stringResource(R.string.athlete_profile_metric_ftp)
    AthleteMetricType.CP_WATTS -> stringResource(R.string.athlete_profile_metric_cp)
    AthleteMetricType.W_PRIME_KJ -> stringResource(R.string.athlete_profile_metric_w_prime)
    AthleteMetricType.HR_MAX_RUN_BPM -> stringResource(R.string.athlete_profile_metric_hr_max_run)
    AthleteMetricType.HR_MAX_BIKE_BPM -> stringResource(R.string.athlete_profile_metric_hr_max_bike)
    AthleteMetricType.LTHR_RUN_BPM -> stringResource(R.string.athlete_profile_metric_lthr_run)
    AthleteMetricType.LTHR_BIKE_BPM -> stringResource(R.string.athlete_profile_metric_lthr_bike)
    AthleteMetricType.LT1_HR_RUN_BPM -> stringResource(R.string.athlete_profile_metric_lt1_hr_run)
    AthleteMetricType.LT1_HR_BIKE_BPM -> stringResource(R.string.athlete_profile_metric_lt1_hr_bike)
    AthleteMetricType.LT1_PWR_BIKE_WATTS -> stringResource(R.string.athlete_profile_metric_lt1_pwr_bike)
}

@Composable
internal fun formatEntryValueWithUnit(entry: AthleteMetricEntry, isImperial: Boolean): String {
    val formattedValue = when (entry.metricType) {
        AthleteMetricType.WEIGHT_KG -> AthleteMetricsPlotMath.formatWeightValue(entry.value, isImperial)
        AthleteMetricType.HR_REST_BPM,
        AthleteMetricType.HR_MAX_RUN_BPM,
        AthleteMetricType.HR_MAX_BIKE_BPM,
        AthleteMetricType.LTHR_RUN_BPM,
        AthleteMetricType.LTHR_BIKE_BPM,
        AthleteMetricType.LT1_HR_RUN_BPM,
        AthleteMetricType.LT1_HR_BIKE_BPM -> AthleteMetricsPlotMath.formatHrRestValue(entry.value)
        AthleteMetricType.FTP_WATTS,
        AthleteMetricType.LT1_PWR_BIKE_WATTS -> AthleteMetricsPlotMath.formatFtpValue(entry.value)
        AthleteMetricType.CP_WATTS -> AthleteMetricsPlotMath.formatCpValue(entry.value)
        AthleteMetricType.W_PRIME_KJ -> AthleteMetricsPlotMath.formatWPrimeValue(entry.value)
    }
    val unitLabel = resolveMetricUnitLabel(entry.metricType, isImperial)
    return stringResource(R.string.athlete_profile_value_with_unit_fmt, formattedValue, unitLabel)
}
