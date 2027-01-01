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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.ui.hrv.HrvContextTagFormatter
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val OVERLAY_SWITCH_SCALE = 0.8f
private const val LEGEND_SWC_FILL_ALPHA = 0.18f
private const val LEGEND_SWC_BORDER_ALPHA = 0.60f
private const val LEGEND_LOAD_BAR_ALPHA = 0.55f
private const val LEGEND_MID_FACTOR = 0.5f
private const val LEGEND_RHR_DASH_ON_PX = 6f
private const val LEGEND_RHR_DASH_OFF_PX = 4f
private const val LEGEND_RHR_RING_RADIUS_DP = 2.6f
private const val LEGEND_RHR_STROKE_DP = 1.6f

/**
 * Longitudinal Heart Rate Variability (HRV) readiness trend card (`REQ-PER-033`, `REQ-HRV-057`, `TST-PER-041`).
 *
 * Visualizes daily resting `ln(rMSSD)` or `rMSSD ms` scatter readings, the 7-day rolling average,
 * and the 60-day Smallest Worthwhile Change (SWC) normal corridor for the selected posture,
 * with optional synchronized daily training-load bars (`D + 0.5`), optional Morning Resting HR
 * (`restingHrBpm`) secondary `bpm` Y-axis overlay (`D`), and gesture-safe scrubbing.
 */
@Composable
fun HrvReadinessTrendCard(
    series: HrvTrendSeries?,
    selectedPosture: HrvPosture,
    onSelectPosture: (HrvPosture) -> Unit,
    metricMode: HrvTrendMetricMode,
    onSelectMetricMode: (HrvTrendMetricMode) -> Unit,
    showTrainingLoad: Boolean,
    onToggleTrainingLoad: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    showRestingHr: Boolean = false,
    onToggleRestingHr: (Boolean) -> Unit = {}
) {
    if (series == null || (series.points.isEmpty() && series.availablePostures.isEmpty())) {
        return
    }

    var activeModality by remember(series.posture, series.availableModalities, series.sensorModality) {
        mutableStateOf(series.sensorModality)
    }
    val displayedSeries = series.seriesByModality[activeModality] ?: series
    val isRhrOverlayVisible = showRestingHr && displayedSeries.hasRestingHr
    val cardSurfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val rhrAccentColor = resolveHrvRestingHrAccentColor(MaterialTheme.colorScheme.surface)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = cardSurfaceColor,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                HrvTrendCardHeader(isRhrOverlayVisible = isRhrOverlayVisible)
                HrvCohortHeaderRow(
                    availablePostures = series.availablePostures.ifEmpty {
                        listOf(HrvPosture.SUPINE, HrvPosture.SEATED, HrvPosture.STANDING)
                    },
                    selectedPosture = selectedPosture,
                    onSelectPosture = onSelectPosture,
                    displayedSeries = displayedSeries
                )
                if (series.availableModalities.size > 1 && selectedPosture != HrvPosture.OVERNIGHT_WEARABLE) {
                    HrvModalitySelector(series.availableModalities, activeModality) { activeModality = it }
                }
                HrvTrendControlsSection(
                    metricMode = metricMode,
                    onSelectMetricMode = onSelectMetricMode,
                    showTrainingLoad = showTrainingLoad,
                    onToggleTrainingLoad = onToggleTrainingLoad,
                    showRestingHr = showRestingHr,
                    onToggleRestingHr = onToggleRestingHr
                )
            }
            HrvTrendChartBody(displayedSeries, selectedPosture, showTrainingLoad, showRestingHr)
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                HrvTrendLegendRow(
                    showTrainingLoadLegend = showTrainingLoad && displayedSeries.maxTrainingLoad > 0.0,
                    showRestingHrLegend = isRhrOverlayVisible,
                    rhrAccentColor = rhrAccentColor,
                    cardSurfaceColor = cardSurfaceColor
                )
            }
        }
    }
}

@Composable
private fun HrvTrendCardHeader(isRhrOverlayVisible: Boolean) {
    val titleRes = if (isRhrOverlayVisible) {
        R.string.hrv_readiness_trend_title_with_rhr
    } else {
        R.string.hrv_readiness_trend_title
    }
    Text(
        text = stringResource(titleRes),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("hrv_readiness_trend_title")
    )
    Text(
        text = stringResource(R.string.hrv_readiness_trend_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun HrvTrendChartBody(
    displayedSeries: HrvTrendSeries,
    selectedPosture: HrvPosture,
    showTrainingLoad: Boolean,
    showRestingHr: Boolean
) {
    if (displayedSeries.points.isEmpty()) {
        val postureLabel = when (selectedPosture) {
            HrvPosture.SUPINE -> stringResource(R.string.morning_hrv_posture_supine)
            HrvPosture.SEATED -> stringResource(R.string.morning_hrv_posture_seated)
            HrvPosture.STANDING -> stringResource(R.string.morning_hrv_posture_standing)
            HrvPosture.OVERNIGHT_WEARABLE -> stringResource(R.string.morning_hrv_posture_overnight_wearable)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.hrv_readiness_no_entries_posture, postureLabel),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        HrvReadinessTrendCanvas(
            series = displayedSeries,
            showTrainingLoad = showTrainingLoad,
            showRestingHr = showRestingHr,
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .padding(start = 4.dp, top = 8.dp, end = 4.dp)
        )
    }
}

@Composable
private fun HrvModalitySelector(
    availableModalities: List<HrvSensorModality>,
    activeModality: HrvSensorModality,
    onSelectModality: (HrvSensorModality) -> Unit
) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp)
            .height(28.dp)
            .testTag("hrv_trend_modality_selector")
    ) {
        availableModalities.forEachIndexed { index, modality ->
            val isSelected = activeModality == modality
            val label = when (modality) {
                HrvSensorModality.ECG -> stringResource(R.string.hrv_modality_ecg_short)
                HrvSensorModality.OPTICAL_PPI -> stringResource(R.string.hrv_modality_optical_ppi_short)
            }
            SegmentedButton(
                selected = isSelected,
                onClick = { onSelectModality(modality) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = availableModalities.size
                ),
                icon = {},
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HrvCohortHeaderRow(
    availablePostures: List<HrvPosture>,
    selectedPosture: HrvPosture,
    onSelectPosture: (HrvPosture) -> Unit,
    displayedSeries: HrvTrendSeries
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hrv_trend_cohort_row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        availablePostures.forEach { posture ->
            val isSelected = posture == selectedPosture
            val postureLabel = when (posture) {
                HrvPosture.SUPINE -> stringResource(R.string.morning_hrv_posture_supine)
                HrvPosture.SEATED -> stringResource(R.string.morning_hrv_posture_seated)
                HrvPosture.STANDING -> stringResource(R.string.morning_hrv_posture_standing)
                HrvPosture.OVERNIGHT_WEARABLE -> stringResource(R.string.morning_hrv_posture_overnight_wearable)
            }
            FilterChip(
                selected = isSelected,
                onClick = { onSelectPosture(posture) },
                label = {
                    Text(
                        text = postureLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }

        if (selectedPosture == HrvPosture.OVERNIGHT_WEARABLE) {
            val latestNote = displayedSeries.points.lastOrNull { it.notes != null }?.notes
            HrvCohortProvenanceBadge(text = parseProvenanceBadge(latestNote))
        } else if (displayedSeries.sensorModality == HrvSensorModality.OPTICAL_PPI) {
            HrvCohortProvenanceBadge(
                text = stringResource(R.string.hrv_modality_optical_ppi_badge),
                modifier = Modifier.testTag("hrv_trend_optical_badge")
            )
        }
    }
}

@Composable
private fun HrvCohortProvenanceBadge(
    text: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun HrvTrendControlsSection(
    metricMode: HrvTrendMetricMode,
    onSelectMetricMode: (HrvTrendMetricMode) -> Unit,
    showTrainingLoad: Boolean,
    onToggleTrainingLoad: (Boolean) -> Unit,
    showRestingHr: Boolean,
    onToggleRestingHr: (Boolean) -> Unit
) {
    HrvMetricModeSelector(
        metricMode = metricMode,
        onSelectMetricMode = onSelectMetricMode
    )
    HrvTrendOverlayToggleRow(
        label = stringResource(R.string.hrv_readiness_toggle_training_load),
        checked = showTrainingLoad,
        onCheckedChange = onToggleTrainingLoad,
        rowTestTag = "hrv_trend_training_load_row",
        switchTestTag = "hrv_trend_training_load_switch",
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
    HrvTrendOverlayToggleRow(
        label = stringResource(R.string.hrv_readiness_toggle_resting_hr),
        checked = showRestingHr,
        onCheckedChange = onToggleRestingHr,
        rowTestTag = "hrv_trend_resting_hr_row",
        switchTestTag = "hrv_trend_resting_hr_switch",
        modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
    )
}

@Composable
private fun HrvMetricModeSelector(
    metricMode: HrvTrendMetricMode,
    onSelectMetricMode: (HrvTrendMetricMode) -> Unit
) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .height(28.dp)
            .testTag("hrv_trend_metric_selector")
    ) {
        HrvTrendMetricMode.entries.forEachIndexed { index, mode ->
            val label = when (mode) {
                HrvTrendMetricMode.LN_RMSSD -> stringResource(R.string.hrv_readiness_metric_ln_rmssd)
                HrvTrendMetricMode.RMSSD -> stringResource(R.string.hrv_readiness_metric_rmssd)
            }
            SegmentedButton(
                selected = metricMode == mode,
                onClick = { onSelectMetricMode(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = 2),
                icon = {},
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (metricMode == mode) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HrvTrendOverlayToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    rowTestTag: String,
    switchTestTag: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag(rowTestTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier
                .height(32.dp)
                .scale(OVERLAY_SWITCH_SCALE)
                .testTag(switchTestTag)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HrvTrendLegendRow(
    showTrainingLoadLegend: Boolean,
    showRestingHrLegend: Boolean,
    rhrAccentColor: Color,
    cardSurfaceColor: Color
) {
    val rollingLineColor = MaterialTheme.colorScheme.primary
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .testTag("hrv_trend_legend_row"),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HrvTrendLegendItem(
            label = stringResource(R.string.hrv_readiness_swc_baseline_label),
            swatch = { HrvSwcLegendSwatch() }
        )
        HrvTrendLegendItem(
            label = stringResource(R.string.hrv_readiness_rolling_avg_label),
            swatch = { HrvRollingLineLegendSwatch(lineColor = rollingLineColor) }
        )
        if (showRestingHrLegend) {
            HrvTrendLegendItem(
                label = stringResource(R.string.hrv_readiness_toggle_resting_hr),
                modifier = Modifier.testTag("hrv_trend_resting_hr_legend"),
                swatch = {
                    HrvRestingHrLegendSwatch(
                        lineColor = rhrAccentColor,
                        dotFillColor = cardSurfaceColor
                    )
                }
            )
        }
        if (showTrainingLoadLegend) {
            HrvTrendLegendItem(
                label = stringResource(R.string.hrv_readiness_toggle_training_load),
                modifier = Modifier.testTag("hrv_trend_training_load_legend"),
                swatch = { HrvLoadBarLegendSwatch() }
            )
        }
    }
}

@Composable
private fun HrvSwcLegendSwatch() {
    Box(
        modifier = Modifier
            .size(width = 14.dp, height = 10.dp)
            .background(
                color = TTColor.ReadinessOptimal.copy(alpha = LEGEND_SWC_FILL_ALPHA),
                shape = RoundedCornerShape(2.dp)
            )
            .border(
                width = 1.dp,
                color = TTColor.ReadinessOptimal.copy(alpha = LEGEND_SWC_BORDER_ALPHA),
                shape = RoundedCornerShape(2.dp)
            )
    )
}

@Composable
private fun HrvRollingLineLegendSwatch(lineColor: Color) {
    Canvas(modifier = Modifier.size(width = 14.dp, height = 8.dp)) {
        val midY = size.height * LEGEND_MID_FACTOR
        drawLine(
            color = lineColor,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 2.5.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HrvRestingHrLegendSwatch(
    lineColor: Color,
    dotFillColor: Color
) {
    Canvas(modifier = Modifier.size(width = 16.dp, height = 10.dp)) {
        val midY = size.height * LEGEND_MID_FACTOR
        val midX = size.width * LEGEND_MID_FACTOR
        val strokePx = LEGEND_RHR_STROKE_DP.dp.toPx()
        val ringRadiusPx = LEGEND_RHR_RING_RADIUS_DP.dp.toPx()
        drawLine(
            color = lineColor,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(LEGEND_RHR_DASH_ON_PX, LEGEND_RHR_DASH_OFF_PX),
                0f
            )
        )
        drawCircle(color = dotFillColor, radius = ringRadiusPx, center = Offset(midX, midY))
        drawCircle(
            color = lineColor,
            radius = ringRadiusPx,
            center = Offset(midX, midY),
            style = Stroke(width = strokePx)
        )
    }
}

@Composable
private fun HrvLoadBarLegendSwatch() {
    Box(
        modifier = Modifier
            .size(width = 8.dp, height = 10.dp)
            .background(
                color = TTColor.PmcAtlMagenta.copy(alpha = LEGEND_LOAD_BAR_ALPHA),
                shape = RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)
            )
    )
}

@Composable
private fun HrvTrendLegendItem(
    label: String,
    swatch: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        swatch()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Suppress("MagicNumber")
@Preview(name = "HRV & RHR Trend - Light Mode", showBackground = true)
@Composable
private fun HrvReadinessTrendCardLightPreview() {
    ATrainingTrackerTheme {
        val samplePoints = listOf(
            HrvTrendPoint(
                "2026-11-01", 1730419200000L, 4.10, 4.05, 3.85, 4.25,
                ReadinessStatus.OPTIMAL, 65.0, restingHrBpm = 50
            ),
            HrvTrendPoint(
                "2026-11-02", 1730505600000L, 4.22, 4.10, 3.85, 4.25,
                ReadinessStatus.OPTIMAL, 40.0, restingHrBpm = 48
            ),
            HrvTrendPoint(
                "2026-11-03", 1730592000000L, 3.78, 4.02, 3.85, 4.25,
                ReadinessStatus.FATIGUED_LOW, 110.0, restingHrBpm = 56
            ),
            HrvTrendPoint(
                "2026-11-04", 1730678400000L, 4.15, 4.06, 3.85, 4.25,
                ReadinessStatus.OPTIMAL, 25.0, restingHrBpm = 51
            ),
            HrvTrendPoint(
                "2026-11-05", 1730764800000L, 4.35, 4.12, 3.85, 4.25,
                ReadinessStatus.ABOVE_NORMAL, 50.0, restingHrBpm = 47
            )
        )
        val series = HrvTrendSeries(
            posture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = samplePoints,
            availablePostures = listOf(HrvPosture.SUPINE, HrvPosture.SEATED),
            yMin = 3.6,
            yMax = 4.5,
            maxTrainingLoad = 110.0
        )
        HrvReadinessTrendCard(
            series = series,
            selectedPosture = HrvPosture.SUPINE,
            onSelectPosture = {},
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            onSelectMetricMode = {},
            showTrainingLoad = true,
            onToggleTrainingLoad = {},
            showRestingHr = true,
            onToggleRestingHr = {}
        )
    }
}

@Suppress("MagicNumber")
@Preview(name = "HRV & RHR Trend - Dark Mode", showBackground = true)
@Composable
private fun HrvReadinessTrendCardDarkPreview() {
    HrvReadinessTrendCardThemedDarkPreview(amoled = false)
}

@Suppress("MagicNumber")
@Preview(name = "HRV & RHR Trend - AMOLED Mode", showBackground = true)
@Composable
private fun HrvReadinessTrendCardAmoledPreview() {
    HrvReadinessTrendCardThemedDarkPreview(amoled = true)
}

@Suppress("MagicNumber")
@Composable
private fun HrvReadinessTrendCardThemedDarkPreview(amoled: Boolean) {
    ATrainingTrackerTheme(darkTheme = true, amoled = amoled) {
        val samplePoints = listOf(
            HrvTrendPoint(
                "2026-11-01", 1730419200000L, 4.10, 4.05, 3.85, 4.25,
                ReadinessStatus.OPTIMAL, 65.0, restingHrBpm = 52
            ),
            HrvTrendPoint(
                "2026-11-02", 1730505600000L, 4.22, 4.10, 3.85, 4.25,
                ReadinessStatus.OPTIMAL, 40.0, restingHrBpm = 49
            )
        )
        val series = HrvTrendSeries(
            posture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = samplePoints,
            availablePostures = listOf(HrvPosture.SUPINE),
            yMin = 3.6,
            yMax = 4.5,
            maxTrainingLoad = 65.0
        )
        HrvReadinessTrendCard(
            series = series,
            selectedPosture = HrvPosture.SUPINE,
            onSelectPosture = {},
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            onSelectMetricMode = {},
            showTrainingLoad = true,
            onToggleTrainingLoad = {},
            showRestingHr = true,
            onToggleRestingHr = {}
        )
    }
}

@Suppress("MagicNumber")
@Preview(name = "HRV Readiness Trend - Sparse Narrow Span (Optical PPI)", showBackground = true)
@Composable
private fun HrvReadinessTrendCardSparseNarrowPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        val samplePoints = listOf(
            HrvTrendPoint(
                "2026-11-28", 1795737600000L, 2.44, null, null, null,
                ReadinessStatus.CALIBRATING, restingHrBpm = 54
            ),
            HrvTrendPoint(
                "2026-11-29", 1795824000000L, 2.55, null, null, null,
                ReadinessStatus.CALIBRATING, restingHrBpm = 51
            )
        )
        val series = HrvTrendSeries(
            posture = HrvPosture.SEATED,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = samplePoints,
            availablePostures = listOf(HrvPosture.SEATED),
            yMin = 2.38,
            yMax = 2.61,
            maxTrainingLoad = 0.0,
            sensorModality = HrvSensorModality.OPTICAL_PPI,
            availableModalities = listOf(HrvSensorModality.OPTICAL_PPI)
        )
        HrvReadinessTrendCard(
            series = series,
            selectedPosture = HrvPosture.SEATED,
            onSelectPosture = {},
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            onSelectMetricMode = {},
            showTrainingLoad = false,
            onToggleTrainingLoad = {}
        )
    }
}

/**
 * Formats scrubbing tooltip lines for [HrvReadinessTrendCanvas], explicitly associating Day `D`'s
 * Morning Resting HR (`restingHrBpm` when [showRestingHr] is active) and localized training load
 * with Day `D` when [showTrainingLoad] is active, and appending localized context tags
 * (`REQ-PER-033`, `REQ-HRV-054`, `REQ-HRV-057`).
 */
@VisibleForTesting
internal fun formatHrvTrendTooltipLines(
    point: HrvTrendPoint,
    metricMode: HrvTrendMetricMode,
    locale: Locale,
    context: Context,
    showTrainingLoad: Boolean = false,
    showRestingHr: Boolean = false
): List<String> {
    val formattedDate = formatShortTooltipDate(point.dateIso, locale)
    val loadValue = point.trainingLoad?.takeIf { it > 0.0 }
    val validRestingHr = if (showRestingHr) point.restingHrBpm?.takeIf { it > 0 } else null

    val lines = mutableListOf<String>()
    if (point.rawValue != null) {
        lines.add(formatPrimaryHrvTooltipLine(formattedDate, point, metricMode, locale))
        validRestingHr?.let { lines.add(context.getString(R.string.morning_hrv_summary_resting_hr, it)) }
        if (showTrainingLoad && loadValue != null) {
            val loadLabel = context.getString(R.string.hrv_readiness_toggle_training_load)
            lines.add(String.format(locale, "%s (%s): %.0f", loadLabel, formattedDate, loadValue))
        }
    } else {
        if (loadValue != null) {
            val loadLabel = context.getString(R.string.hrv_readiness_toggle_training_load)
            lines.add(String.format(locale, "%s: %s %.0f", formattedDate, loadLabel, loadValue))
        } else {
            lines.add(formattedDate)
        }
        validRestingHr?.let { lines.add(context.getString(R.string.morning_hrv_summary_resting_hr, it)) }
    }

    HrvContextTagFormatter.formatSummary(point.contextTags, context)?.let { lines.add(it) }
    return lines
}

private fun formatShortTooltipDate(dateIso: String, locale: Locale): String = try {
    LocalDate.parse(dateIso).format(DateTimeFormatter.ofPattern("d MMM", locale))
} catch (_: Exception) {
    dateIso
}

private fun formatPrimaryHrvTooltipLine(
    formattedDate: String,
    point: HrvTrendPoint,
    metricMode: HrvTrendMetricMode,
    locale: Locale
): String {
    val raw = point.rawValue ?: return formattedDate
    val valStr = if (metricMode == HrvTrendMetricMode.LN_RMSSD) {
        String.format(locale, "%.2f", raw)
    } else {
        String.format(locale, "%.1f ms", raw)
    }
    val swcStr = if (point.swcLower != null && point.swcUpper != null) {
        String.format(locale, " [SWC: %.2f – %.2f]", point.swcLower, point.swcUpper)
    } else {
        ""
    }
    return "$formattedDate: $valStr$swcStr"
}

/**
 * Parses source provenance badge text from notes string (`REQ-PER-033.1`, `REQ-PER-031.4`).
 * Supports both single-package (`HealthConnect:fi.polar.polarflow`) and multi-package
 * (`HealthConnect:com.ouraring.oura,fi.polar.polarflow`) provenance formats.
 */
@VisibleForTesting
internal fun parseProvenanceBadge(notes: String?): String {
    if (notes == null || !notes.startsWith("HealthConnect", ignoreCase = true)) return "Health Connect"
    val parts = notes.split(":")
    if (parts.size >= 2) {
        val appNames = parts[1]
            .split(",")
            .map { resolveWearableAppName(it.trim().lowercase()) }
            .filter { it.isNotBlank() }
            .distinct()
        if (appNames.isNotEmpty()) {
            return "Health Connect (${appNames.joinToString(" / ")})"
        }
    }
    return "Health Connect"
}

private fun resolveWearableAppName(pkg: String): String = when {
    pkg.isBlank() -> ""
    pkg.contains("oura") -> "Oura"
    pkg.contains("fitbit") -> "Fitbit"
    pkg.contains("whoop") -> "Whoop"
    pkg.contains("garmin") -> "Garmin"
    pkg.contains("shealth") || pkg.contains("samsung") -> "Samsung Health"
    pkg.contains("fitness") || pkg.contains("google") -> "Google Fit"
    pkg.contains("withings") -> "Withings"
    pkg.contains("polar") -> "Polar"
    pkg.contains("coros") -> "Coros"
    else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
}
