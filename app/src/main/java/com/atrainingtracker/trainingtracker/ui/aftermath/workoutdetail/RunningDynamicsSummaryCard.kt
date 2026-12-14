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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.StepLengthFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalOscillationFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalRatioFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.RunningDynamicsMetricRange
import com.atrainingtracker.trainingtracker.ui.aftermath.RunningDynamicsSummary
import com.atrainingtracker.trainingtracker.ui.map.RunningDynamicsChartMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.atrainingtracker.trainingtracker.ui.tracking.GroundContactBalanceBar
import com.atrainingtracker.trainingtracker.ui.tracking.GroundContactBalanceMath
import java.util.Locale
import kotlin.math.roundToInt

private const val FORM_BAND_1 = 1
private const val FORM_BAND_2 = 2
private const val FORM_BAND_3 = 3
private const val FORM_BAND_4 = 4

private data class RunningDynamicsTileSpec(
    val testTag: String,
    val label: String,
    val primaryValue: String,
    val rangeText: String?,
    val formBandIndex: Int? = null
)

/**
 * Dedicated collapsible Aftermath summary card presenting post-workout Running Dynamics
 * averages, min/max bounds, Garmin 5-tier physiological form badges, and a visual L/R GCT Balance
 * symmetry gauge (`REQ-REV-029.3`, `ATT-8194`).
 *
 * Strictly hides itself when [summary] is `null` or empty (zero empty placeholder clutter).
 */
@Composable
fun RunningDynamicsSummaryCard(
    summary: RunningDynamicsSummary?,
    modifier: Modifier = Modifier,
    workoutId: Long = 0L,
    unitOverride: MyUnits? = null,
    initiallyExpanded: Boolean = true,
    tuningConfig: TuningConfig? = null
) {
    val effectiveSummary = remember(summary, tuningConfig) {
        if (summary == null) {
            null
        } else if (tuningConfig != null) {
            summary.filterVisible(tuningConfig)
        } else {
            summary
        }
    }
    if (effectiveSummary == null || !effectiveSummary.hasAnyMetric) return

    var isExpanded by rememberSaveable(workoutId) { mutableStateOf(initiallyExpanded) }
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        configuration.locales.let { if (it.isEmpty) Locale.getDefault() else it[0] }
    }
    val unit = unitOverride ?: remember {
        runCatching { TrainingApplication.getUnit() }.getOrDefault(MyUnits.METRIC)
    }
    val isDark = TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
    val scalarTiles = buildRunningDynamicsScalarTiles(effectiveSummary, unit, locale)

    ElevatedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("running_dynamics_summary_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            RunningDynamicsCardHeader(
                isExpanded = isExpanded,
                onToggle = { isExpanded = !isExpanded }
            )
            AnimatedVisibility(visible = isExpanded) {
                RunningDynamicsSummaryBody(
                    scalarTiles = scalarTiles,
                    balanceRange = effectiveSummary.groundContactBalancePct?.takeIf { it.hasValue },
                    isDark = isDark,
                    locale = locale
                )
            }
        }
    }
}

@Composable
private fun buildRunningDynamicsScalarTiles(
    summary: RunningDynamicsSummary,
    unit: MyUnits,
    locale: Locale
): List<RunningDynamicsTileSpec> {
    val stepFormatter = remember { StepLengthFormatter() }
    val voFormatter = remember { VerticalOscillationFormatter() }
    val vrFormatter = remember { VerticalRatioFormatter() }
    val stepUnit = stringResource(
        if (unit == MyUnits.IMPERIAL) R.string.units_altitude_short_imperial else R.string.units_altitude_short_metric
    )
    val voUnit = stringResource(if (unit == MyUnits.IMPERIAL) R.string.units_inch else R.string.units_cm)
    val msUnit = stringResource(R.string.units_time_ms)
    return listOfNotNull(
        buildScalarTileSpec(
            range = summary.stepLengthM,
            testTag = "rd_tile_step_length",
            label = stringResource(R.string.step_length),
            formatter = { "${stepFormatter.format(it, unit, locale)} $stepUnit" },
            bandResolver = null
        ),
        buildScalarTileSpec(
            range = summary.verticalOscillationCm,
            testTag = "rd_tile_vertical_oscillation",
            label = stringResource(R.string.vertical_oscillation),
            formatter = { "${voFormatter.format(it, unit, locale)} $voUnit" },
            bandResolver = { cm ->
                RunningDynamicsChartMath.determineVerticalOscillationBand(
                    displayValue = RunningDynamicsChartMath.verticalOscillationToDisplayUnit(cm, unit),
                    unit = unit
                )
            }
        ),
        buildScalarTileSpec(
            range = summary.verticalRatioPct,
            testTag = "rd_tile_vertical_ratio",
            label = stringResource(R.string.vertical_ratio),
            formatter = { vrFormatter.formatWithUnits(it, locale) },
            bandResolver = RunningDynamicsChartMath::determineVerticalRatioBand
        ),
        buildScalarTileSpec(
            range = summary.groundContactTimeMs,
            testTag = "rd_tile_ground_contact_time",
            label = stringResource(R.string.ground_contact_time),
            formatter = { String.format(locale, "%d %s", it.roundToInt(), msUnit) },
            bandResolver = RunningDynamicsChartMath::determineGroundContactTimeBand
        )
    )
}

@Composable
private fun buildScalarTileSpec(
    range: RunningDynamicsMetricRange?,
    testTag: String,
    label: String,
    formatter: (Double) -> String,
    bandResolver: ((Double) -> Int)?
): RunningDynamicsTileSpec? {
    val validRange = range?.takeIf { it.hasValue } ?: return null
    val primary = validRange.primaryValue?.let(formatter) ?: "--"
    val rangeStr = formatMinMaxRange(validRange.min, validRange.max, formatter)
    val band = validRange.primaryValue?.let { bandResolver?.invoke(it) }
    return RunningDynamicsTileSpec(testTag, label, primary, rangeStr, band)
}

@Composable
private fun RunningDynamicsCardHeader(
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    val toggleCd = stringResource(
        if (isExpanded) R.string.running_dynamics_collapse_cd else R.string.running_dynamics_expand_cd
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag("running_dynamics_summary_header"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_cadence),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.workout_detail_section_running_dynamics),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onToggle,
            modifier = Modifier
                .size(48.dp)
                .testTag("running_dynamics_toggle_button")
        ) {
            Icon(
                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = toggleCd,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RunningDynamicsSummaryBody(
    scalarTiles: List<RunningDynamicsTileSpec>,
    balanceRange: RunningDynamicsMetricRange?,
    isDark: Boolean,
    locale: Locale
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp)
            .testTag("running_dynamics_summary_body"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
        if (scalarTiles.isNotEmpty()) {
            RunningDynamicsScalarGrid(scalarTiles = scalarTiles, isDark = isDark)
        }
        if (balanceRange != null) {
            if (scalarTiles.isNotEmpty()) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )
            }
            RunningDynamicsBalanceSection(balanceRange = balanceRange, locale = locale)
        }
    }
}

@Composable
private fun RunningDynamicsScalarGrid(
    scalarTiles: List<RunningDynamicsTileSpec>,
    isDark: Boolean
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        scalarTiles.chunked(2).forEach { rowTiles ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowTiles.forEach { spec ->
                    RunningDynamicsMetricTile(
                        spec = spec,
                        isDark = isDark,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
                if (rowTiles.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunningDynamicsBalanceSection(
    balanceRange: RunningDynamicsMetricRange,
    locale: Locale
) {
    val gctBalanceFormatter = remember { GroundContactBalanceFormatter() }
    val leftShort = stringResource(R.string.gct_balance_left_short)
    val rightShort = stringResource(R.string.gct_balance_right_short)
    val balanceState = GroundContactBalanceMath.calculateBalanceState(balanceRange.primaryValue)
    val balanceRangeText = formatMinMaxRange(balanceRange.min, balanceRange.max) {
        gctBalanceFormatter.formatDominant(it, locale, leftShort, rightShort)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rd_gct_balance_section"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.ground_contact_balance),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp)
            )
            balanceRangeText?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        GroundContactBalanceBar(state = balanceState, trackHeight = 10.dp, showDirectionalPercentages = true)
    }
}

@Composable
private fun RunningDynamicsMetricTile(
    spec: RunningDynamicsTileSpec,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val formColor = spec.formBandIndex?.let { TTColor.runningFormBandColor(it, isDarkTheme = isDark) }
    val bandLabel = spec.formBandIndex?.let { stringResource(resolveRunningFormBandLabelRes(it)) }
    val borderColor = formColor?.copy(alpha = 0.35f) ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(width = 0.5.dp, color = borderColor),
        modifier = modifier.testTag(spec.testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = spec.primaryValue,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            spec.rangeText?.let { range ->
                Text(
                    text = range,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (formColor != null && bandLabel != null) {
                RunningDynamicsFormBadgePill(label = bandLabel, formColor = formColor, isDark = isDark)
            }
        }
    }
}

@Composable
private fun RunningDynamicsFormBadgePill(
    label: String,
    formColor: Color,
    isDark: Boolean
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = formColor.copy(alpha = if (isDark) 0.22f else 0.14f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = formColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun formatMinMaxRange(
    min: Double?,
    max: Double?,
    formatter: (Double) -> String
): String? {
    if (min == null || max == null) return null
    return stringResource(
        R.string.running_dynamics_summary_range_format,
        formatter(min),
        formatter(max)
    )
}

private fun resolveRunningFormBandLabelRes(bandIndex: Int): Int = when (bandIndex) {
    FORM_BAND_1 -> R.string.running_form_band_1_short
    FORM_BAND_2 -> R.string.running_form_band_2_short
    FORM_BAND_3 -> R.string.running_form_band_3_short
    FORM_BAND_4 -> R.string.running_form_band_4_short
    else -> R.string.running_form_band_5_short
}

private val PREVIEW_SUMMARY = RunningDynamicsSummary(
    stepLengthM = RunningDynamicsMetricRange(avg = 1.18, min = 0.94, max = 1.34),
    verticalOscillationCm = RunningDynamicsMetricRange(avg = 7.6, min = 6.2, max = 9.1),
    verticalRatioPct = RunningDynamicsMetricRange(avg = 6.4, min = 5.4, max = 8.1),
    groundContactTimeMs = RunningDynamicsMetricRange(avg = 232.0, min = 204.0, max = 268.0),
    groundContactBalancePct = RunningDynamicsMetricRange(avg = 51.8, min = 49.4, max = 52.6)
)

@Preview(name = "Running Dynamics Summary - Light", showBackground = true, widthDp = 380)
@Composable
private fun PreviewRunningDynamicsSummaryCardLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(modifier = Modifier.padding(16.dp)) {
            RunningDynamicsSummaryCard(summary = PREVIEW_SUMMARY, unitOverride = MyUnits.METRIC)
        }
    }
}

@Preview(name = "Running Dynamics Summary - Dark", showBackground = true, widthDp = 380)
@Composable
private fun PreviewRunningDynamicsSummaryCardDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface(modifier = Modifier.padding(16.dp)) {
            RunningDynamicsSummaryCard(summary = PREVIEW_SUMMARY, unitOverride = MyUnits.METRIC)
        }
    }
}

@Preview(name = "Running Dynamics Summary - AMOLED Collapsed", showBackground = true, widthDp = 380)
@Composable
private fun PreviewRunningDynamicsSummaryCardAmoledCollapsed() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            RunningDynamicsSummaryCard(
                summary = PREVIEW_SUMMARY,
                unitOverride = MyUnits.IMPERIAL,
                initiallyExpanded = false
            )
        }
    }
}
