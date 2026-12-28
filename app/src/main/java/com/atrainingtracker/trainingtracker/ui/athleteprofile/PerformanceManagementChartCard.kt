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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.physiology.AcwrZone
import com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint
import com.atrainingtracker.trainingtracker.physiology.PmcSummaryResult
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.TsbReadinessZone
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.dialogs.PmcAcwrInfoDialog
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Performance Management Chart (PMC) card displaying current Fitness (CTL), Fatigue (ATL),
 * Form / Race-Readiness (TSB), Workload Ratio (ACWR), 7d Ramp Rate, a responsive 3-curve
 * legend, the interactive multi-curve time-series Canvas chart, a synced zone-banded ACWR
 * trend chart with optional `28d` overlay toggle, and an on-demand `(i)` explanation sheet
 * (`REQ-UI-401.3`, `REQ-UI-2791`, `REQ-UI-2814`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PerformanceManagementChartCard(
    pmcSummary: PmcSummaryResult,
    pmcPlotPoints: List<PmcDailyPoint>,
    selectedPmcTimeRange: MetricsTimeRange = MetricsTimeRange.THREE_MONTHS,
    onSelectPmcTimeRange: (MetricsTimeRange) -> Unit = {},
    modifier: Modifier = Modifier,
    initialShowChronic28dOverlay: Boolean = false,
    showChronic28dOverlay: Boolean? = null,
    onToggleChronic28dOverlay: ((Boolean) -> Unit)? = null
) {
    val currentLocale = LocalConfiguration.current.safePrimaryLocale()
    val neutralBorderColor = MaterialTheme.colorScheme.outlineVariant
    val ctlLabel = stringResource(R.string.athlete_profile_pmc_ctl_label)
    val atlLabel = stringResource(R.string.athlete_profile_pmc_atl_label)
    val tsbLabel = stringResource(R.string.athlete_profile_pmc_tsb_label)
    val ambientCallbacks = LocalPmcChartCallbacks.current
    val resolvedShowChronic28dOverlay = showChronic28dOverlay ?: ambientCallbacks.showChronic28dOverlay
    val resolvedOnToggleChronic28dOverlay = onToggleChronic28dOverlay ?: ambientCallbacks.onToggleChronic28dOverlay
    var localShowChronic28dOverlay by rememberSaveable(initialShowChronic28dOverlay) {
        mutableStateOf(initialShowChronic28dOverlay)
    }
    val effectiveShowChronic28dOverlay = resolvedShowChronic28dOverlay ?: localShowChronic28dOverlay
    var showPmcInfoDialog by rememberSaveable { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PmcCardHeaderRow(onInfoClick = { showPmcInfoDialog = true })
            PmcPlottedKpiRow(pmcSummary, currentLocale, ctlLabel, atlLabel, tsbLabel)
            PmcDerivedKpiRow(pmcSummary, pmcPlotPoints.isNotEmpty(), currentLocale, neutralBorderColor)
            PmcTimeRangeSelectorRow(selectedPmcTimeRange, onSelectPmcTimeRange)
            PmcChartLegendRow(ctlLabel, atlLabel, tsbLabel)
            PerformanceManagementChartCanvas(
                points = pmcPlotPoints,
                showChronic28dOverlay = effectiveShowChronic28dOverlay,
                modifier = Modifier.fillMaxWidth().height(190.dp).testTag("pmc_chart_canvas")
            )
            if (pmcPlotPoints.isNotEmpty()) {
                AcwrTrendChartSection(
                    points = pmcPlotPoints,
                    showChronic28dOverlay = effectiveShowChronic28dOverlay,
                    onToggleChronic28dOverlay = {
                        val next = !effectiveShowChronic28dOverlay
                        if (resolvedOnToggleChronic28dOverlay != null) {
                            resolvedOnToggleChronic28dOverlay(next)
                        } else {
                            localShowChronic28dOverlay = next
                        }
                    }
                )
            }
        }
    }

    if (showPmcInfoDialog) {
        PmcAcwrInfoDialog(onDismissRequest = { showPmcInfoDialog = false })
    }
}

@Composable
private fun PmcCardHeaderRow(onInfoClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.athlete_profile_pmc_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onInfoClick,
            modifier = Modifier
                .size(48.dp)
                .testTag("pmc_info_button")
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = stringResource(R.string.pmc_info_dialog_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PmcChartLegendRow(ctlLabel: String, atlLabel: String, tsbLabel: String) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().testTag("pmc_chart_legend"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PmcLegendItem(color = TTColor.PmcCtlBlue, label = ctlLabel, testTag = "pmc_legend_ctl")
        PmcLegendItem(color = TTColor.PmcAtlMagenta, label = atlLabel, testTag = "pmc_legend_atl")
        PmcLegendItem(color = TTColor.PmcTsbAmber, label = tsbLabel, testTag = "pmc_legend_tsb")
    }
}

@Composable
private fun PmcPlottedKpiRow(
    pmcSummary: PmcSummaryResult,
    currentLocale: java.util.Locale,
    ctlLabel: String,
    atlLabel: String,
    tsbLabel: String
) {
    val (tsbZoneText, tsbZoneColor) = when (pmcSummary.currentTsbZone) {
        TsbReadinessZone.FRESH_RACE_READY ->
            stringResource(R.string.athlete_profile_pmc_zone_fresh) to TTColor.PmcFreshGreen
        TsbReadinessZone.NEUTRAL ->
            stringResource(R.string.athlete_profile_pmc_zone_neutral) to MaterialTheme.colorScheme.onSurfaceVariant
        TsbReadinessZone.OPTIMAL_OVERLOAD ->
            stringResource(R.string.athlete_profile_pmc_zone_optimal) to TTColor.PmcOptimalBlue
        TsbReadinessZone.HIGH_FATIGUE_RISK ->
            stringResource(R.string.athlete_profile_pmc_zone_fatigue) to MaterialTheme.colorScheme.error
    }
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag("pmc_row_plotted"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PmcStatBadge(
            label = ctlLabel,
            valueText = String.format(currentLocale, "%.1f", pmcSummary.currentCtl),
            badgeText = null,
            borderColor = TTColor.PmcCtlBlue,
            statusColor = TTColor.PmcCtlBlue,
            emphasizeBorder = true,
            cardTestTag = "pmc_card_ctl",
            labelTestTag = "pmc_label_ctl",
            modifier = Modifier.weight(1f)
        )
        PmcStatBadge(
            label = atlLabel,
            valueText = String.format(currentLocale, "%.1f", pmcSummary.currentAtl),
            badgeText = null,
            borderColor = TTColor.PmcAtlMagenta,
            statusColor = TTColor.PmcAtlMagenta,
            emphasizeBorder = true,
            cardTestTag = "pmc_card_atl",
            labelTestTag = "pmc_label_atl",
            modifier = Modifier.weight(1f)
        )
        PmcStatBadge(
            label = tsbLabel,
            valueText = String.format(currentLocale, "%+.1f", pmcSummary.currentTsb),
            badgeText = tsbZoneText,
            borderColor = TTColor.PmcTsbAmber,
            statusColor = tsbZoneColor,
            emphasizeBorder = true,
            cardTestTag = "pmc_card_tsb",
            labelTestTag = "pmc_label_tsb",
            badgeTextTestTag = "pmc_tsb_readiness_text",
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PmcDerivedKpiRow(
    pmcSummary: PmcSummaryResult,
    hasPlotPoints: Boolean,
    currentLocale: java.util.Locale,
    neutralBorderColor: Color
) {
    val isAcwrBuildingBase = pmcSummary.currentAcwr == null &&
        (pmcSummary.dailyPoints.isNotEmpty() || hasPlotPoints)
    val (acwrZoneText, acwrStatusColor) = when (pmcSummary.currentAcwrZone) {
        AcwrZone.UNDER_TRAINING ->
            stringResource(R.string.athlete_profile_pmc_acwr_under) to MaterialTheme.colorScheme.onSurfaceVariant
        AcwrZone.SWEET_SPOT ->
            stringResource(R.string.athlete_profile_pmc_acwr_sweet_spot) to TTColor.PmcFreshGreen
        AcwrZone.HIGH_LOAD_CAUTION ->
            stringResource(R.string.athlete_profile_pmc_acwr_caution) to TTColor.PmcCautionOrange
        AcwrZone.DANGER_ZONE ->
            stringResource(R.string.athlete_profile_pmc_acwr_danger) to MaterialTheme.colorScheme.error
        null -> (if (isAcwrBuildingBase) stringResource(R.string.athlete_profile_pmc_acwr_building_base) else null) to
            MaterialTheme.colorScheme.onSurfaceVariant
    }
    val rampBadgeText = if (pmcSummary.isAggressiveRampUp) {
        stringResource(R.string.athlete_profile_pmc_ramp_warning)
    } else {
        null
    }
    val rampStatusColor = if (pmcSummary.isAggressiveRampUp) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag("pmc_row_derived"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PmcStatBadge(
            label = stringResource(R.string.athlete_profile_pmc_acwr_label),
            valueText = pmcSummary.currentAcwr?.let { String.format(currentLocale, "%.2f", it) } ?: "—",
            badgeText = acwrZoneText,
            borderColor = neutralBorderColor,
            statusColor = acwrStatusColor,
            emphasizeBorder = false,
            cardTestTag = "pmc_card_acwr",
            valueTextTestTag = "pmc_acwr_value_text",
            badgeTextTestTag = "pmc_acwr_zone_text",
            modifier = Modifier.weight(1f)
        )
        PmcStatBadge(
            label = stringResource(R.string.athlete_profile_pmc_ramp_label),
            valueText = stringResource(R.string.athlete_profile_pmc_ramp_format, pmcSummary.currentRampRate7d),
            badgeText = rampBadgeText,
            borderColor = neutralBorderColor,
            statusColor = rampStatusColor,
            emphasizeBorder = false,
            cardTestTag = "pmc_card_ramp",
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PmcTimeRangeSelectorRow(
    selectedPmcTimeRange: MetricsTimeRange,
    onSelectPmcTimeRange: (MetricsTimeRange) -> Unit
) {
    // Time Range Selector Pills (Rule 38: compact non-wrapping single-line pills)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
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
                selected = selectedPmcTimeRange == range,
                onClick = { onSelectPmcTimeRange(range) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("pmc_range_${range.name}")
            )
        }
    }
}

@Composable
private fun PmcLegendItem(
    color: Color,
    label: String,
    testTag: String
) {
    Row(
        modifier = Modifier.testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 12.dp, height = 3.dp)
                .background(color = color, shape = RoundedCornerShape(2.dp))
        )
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

@Composable
private fun PmcStatBadge(
    label: String,
    valueText: String,
    badgeText: String?,
    borderColor: Color,
    statusColor: Color,
    emphasizeBorder: Boolean,
    modifier: Modifier = Modifier,
    cardTestTag: String? = null,
    labelTestTag: String? = null,
    valueTextTestTag: String? = null,
    badgeTextTestTag: String? = null
) {
    val cardModifier = if (cardTestTag != null) {
        modifier.fillMaxHeight().testTag(cardTestTag)
    } else {
        modifier.fillMaxHeight()
    }
    Surface(
        modifier = cardModifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
        border = BorderStroke(
            width = if (emphasizeBorder) 1.5.dp else 1.dp,
            color = borderColor.copy(alpha = if (emphasizeBorder) 0.85f else 0.55f)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                softWrap = true,
                overflow = TextOverflow.Ellipsis,
                modifier = if (labelTestTag != null) Modifier.testTag(labelTestTag) else Modifier
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = if (valueTextTestTag != null) Modifier.testTag(valueTextTestTag) else Modifier
            )
            if (!badgeText.isNullOrEmpty()) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        letterSpacing = 0.sp,
                        hyphens = Hyphens.Auto
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    maxLines = 2,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (badgeTextTestTag != null) Modifier.testTag(badgeTextTestTag) else Modifier
                )
            }
        }
    }
}

private data class PmcCanvasGeometry(
    val leftPad: Float,
    val topPad: Float,
    val plotW: Float,
    val plotH: Float,
    val yAxisScale: PmcYAxisScale
)

private data class PmcCanvasColors(
    val ctl: Color,
    val atl: Color,
    val tsb: Color,
    val chronic28d: Color,
    val grid: Color,
    val zeroLine: Color,
    val label: Color
)

private const val PMC_LEFT_PAD_DP = 40
private const val PMC_RIGHT_PAD_DP = 14
private const val PMC_TOP_PAD_DP = 16
private const val PMC_BOTTOM_PAD_DP = 24
private const val PMC_TICK_MIN_GAP_DP = 10
private const val PMC_TEXT_SP = 10
private const val PMC_TOOLTIP_TEXT_SP = 9.5f
private const val PMC_DASH_ON_DP = 6
private const val PMC_DASH_OFF_DP = 4
private const val PMC_CURSOR_DASH_ON = 6f
private const val PMC_CURSOR_DASH_OFF = 4f
private const val PMC_ZERO_EPSILON = 1e-4f
private const val PMC_GRID_ALPHA = 0.45f
private const val PMC_ZERO_LINE_ALPHA = 0.85f
private const val PMC_CTL_FILL_ALPHA = 0.22f
private const val PMC_CURSOR_ALPHA = 0.70f
private const val PMC_TSB_STROKE_DP = 1.8f
private const val PMC_ATL_STROKE_DP = 2.0f
private const val PMC_CTL_STROKE_DP = 2.5f
private const val PMC_ZERO_STROKE_DP = 1.4f
private const val PMC_DOT_RADIUS_DP = 3.5f
private const val PMC_CTL_DOT_RADIUS_DP = 4f
private const val PMC_SCRUB_CTL_DOT_DP = 4.5f
private const val PMC_LABEL_X_DP = 4
private const val PMC_LABEL_Y_OFFSET_DP = 3.5f
private const val PMC_TOOLTIP_Y_OFFSET_DP = 3
private const val PMC_HALF = 0.5f

private class PmcDrawBuffers(
    val chronicDashEffect: PathEffect,
    val cursorDashEffect: PathEffect
) {
    val fillPath = Path()
    val linePath = Path()
}

internal fun findNearestPmcPoint(
    touchX: Float,
    leftPad: Float,
    plotW: Float,
    points: List<PmcDailyPoint>
): PmcDailyPoint? {
    if (points.isEmpty() || plotW <= 0f) return null
    val minTs = points.first().dayStartTimestampMs
    val maxTs = points.last().dayStartTimestampMs
    val tsSpan = (maxTs - minTs).coerceAtLeast(1L)
    return if (points.size == 1 || tsSpan <= 1L) {
        points.first()
    } else {
        val frac = ((touchX.coerceIn(leftPad, leftPad + plotW) - leftPad) / plotW).coerceIn(0f, 1f)
        val targetTs = minTs + (frac * tsSpan).toLong()
        points.minByOrNull { abs(it.dayStartTimestampMs - targetTs) }
    }
}

/**
 * Multi-curve Canvas chart plotting Fitness (CTL — blue area/line), Fatigue (ATL — magenta line),
 * Form / Race-Readiness (TSB — amber line), and optional dashed 28-day chronic load with hoisted
 * draw buffers, intermediate X-axis ticks (`§2.6`), and interactive horizontal touch scrubbing
 * (`REQ-UI-401.3`, `REQ-UI-2791.3`, `REQ-UI-2791.4`, `REQ-UI-2814.2`, `REQ-UI-2826.2`).
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun PerformanceManagementChartCanvas(
    points: List<PmcDailyPoint>,
    modifier: Modifier = Modifier,
    showChronic28dOverlay: Boolean = false
) {
    if (points.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.athlete_profile_pmc_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val currentLocale = LocalConfiguration.current.safePrimaryLocale()
    val isDarkSurface = TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
    val colors = PmcCanvasColors(
        ctl = TTColor.PmcCtlBlue,
        atl = TTColor.PmcAtlMagenta,
        tsb = TTColor.PmcTsbAmber,
        chronic28d = if (isDarkSurface) TTColor.PmcChronic28dTealDark else TTColor.PmcChronic28dTeal,
        grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = PMC_GRID_ALPHA),
        zeroLine = MaterialTheme.colorScheme.outlineVariant.copy(alpha = PMC_ZERO_LINE_ALPHA),
        label = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val cursorColor = MaterialTheme.colorScheme.onSurface

    val yAxisScale = remember(points, showChronic28dOverlay) {
        AthleteMetricsPlotMath.computePmcYAxisScale(
            points = points,
            includeChronic28d = showChronic28dOverlay
        )
    }
    val textPaint = remember(density, colors.label) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = colors.label.toArgb()
            textSize = with(density) { PMC_TEXT_SP.sp.toPx() }
        }
    }
    val tooltipPaint = remember(density, colors.label) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = colors.label.toArgb()
            textSize = with(density) { PMC_TOOLTIP_TEXT_SP.sp.toPx() }
            isFakeBoldText = true
        }
    }
    val buffers = remember(density) {
        PmcDrawBuffers(
            chronicDashEffect = PathEffect.dashPathEffect(
                with(density) { floatArrayOf(PMC_DASH_ON_DP.dp.toPx(), PMC_DASH_OFF_DP.dp.toPx()) },
                0f
            ),
            cursorDashEffect = PathEffect.dashPathEffect(floatArrayOf(PMC_CURSOR_DASH_ON, PMC_CURSOR_DASH_OFF), 0f)
        )
    }

    var scrubbedPoint by remember { mutableStateOf<PmcDailyPoint?>(null) }
    LaunchedEffect(points) { scrubbedPoint = null }

    val latestPoints by rememberUpdatedState(points)
    val latestTouchSlop by rememberUpdatedState(touchSlop)

    val scrubModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var isDragging = false
            var isVertical = false
            val leftPadPx = PMC_LEFT_PAD_DP.dp.toPx()
            val plotWPx = (size.width - leftPadPx - PMC_RIGHT_PAD_DP.dp.toPx()).coerceAtLeast(1f)
            scrubbedPoint = findNearestPmcPoint(down.position.x, leftPadPx, plotWPx, latestPoints)
            while (true) {
                val pressed = awaitPointerEvent().changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    scrubbedPoint = null
                    break
                }
                if (pressed.size == 1) {
                    val pointer = pressed[0]
                    val dx = pointer.position.x - down.position.x
                    val dy = pointer.position.y - down.position.y
                    if (!isDragging && !isVertical) {
                        val slop = latestTouchSlop
                        if (ChartGestureDisambiguator.isDominantVertical(dx, dy, slop)) {
                            isVertical = true
                            scrubbedPoint = null
                        } else if (ChartGestureDisambiguator.isDominantHorizontal(dx, dy, slop)) {
                            isDragging = true
                        }
                    }
                    if (isDragging) {
                        pointer.consume()
                        scrubbedPoint = findNearestPmcPoint(pointer.position.x, leftPadPx, plotWPx, latestPoints)
                    }
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .testTag("pmc_chart_canvas")
            .then(scrubModifier)
    ) {
        val leftPad = PMC_LEFT_PAD_DP.dp.toPx()
        val rightPad = PMC_RIGHT_PAD_DP.dp.toPx()
        val topPad = PMC_TOP_PAD_DP.dp.toPx()
        val bottomPad = PMC_BOTTOM_PAD_DP.dp.toPx()
        val geom = PmcCanvasGeometry(
            leftPad = leftPad,
            topPad = topPad,
            plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f),
            plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f),
            yAxisScale = yAxisScale
        )

        drawPmcGridAndLabels(geom, colors, textPaint)
        drawPmcSeriesCurves(points, geom, colors, showChronic28dOverlay, buffers)
        drawPmcDateLabels(points, geom, textPaint, currentLocale)
        scrubbedPoint?.let { active ->
            drawPmcScrubOverlay(
                active = active,
                points = points,
                geom = geom,
                colors = colors,
                cursorColor = cursorColor,
                tooltipPaint = tooltipPaint,
                dashEffect = buffers.cursorDashEffect,
                locale = currentLocale
            )
        }
    }
}

private fun DrawScope.drawPmcGridAndLabels(
    geom: PmcCanvasGeometry,
    colors: PmcCanvasColors,
    textPaint: android.graphics.Paint
) {
    val yMin = geom.yAxisScale.yMin.toDouble()
    val yRange = (geom.yAxisScale.yMax.toDouble() - yMin).coerceAtLeast(1.0)
    for (tick in geom.yAxisScale.ticks) {
        val frac = ((tick.toDouble() - yMin) / yRange).toFloat().coerceIn(0f, 1f)
        val y = geom.topPad + geom.plotH * (1f - frac)
        val isZero = abs(tick) < PMC_ZERO_EPSILON
        drawLine(
            color = if (isZero) colors.zeroLine else colors.grid,
            start = Offset(geom.leftPad, y),
            end = Offset(geom.leftPad + geom.plotW, y),
            strokeWidth = if (isZero) PMC_ZERO_STROKE_DP.dp.toPx() else 1.dp.toPx()
        )
        drawContext.canvas.nativeCanvas.drawText(
            tick.roundToInt().toString(),
            PMC_LABEL_X_DP.dp.toPx(),
            y + PMC_LABEL_Y_OFFSET_DP.dp.toPx(),
            textPaint
        )
    }
}

private fun DrawScope.drawPmcSeriesCurves(
    points: List<PmcDailyPoint>,
    geom: PmcCanvasGeometry,
    colors: PmcCanvasColors,
    showChronic28dOverlay: Boolean,
    buffers: PmcDrawBuffers
) {
    val ctlOffsets = mapPmcSeries(points, geom) { it.ctl }
    val atlOffsets = mapPmcSeries(points, geom) { it.atl }
    val tsbOffsets = mapPmcSeries(points, geom) { it.tsb }
    val chronic28dOffsets = if (showChronic28dOverlay) mapPmcSeries(points, geom) { it.chronicLoad28d } else emptyList()

    if (ctlOffsets.size >= 2) {
        drawPmcCtlAreaFill(points, ctlOffsets, geom, colors.ctl, buffers.fillPath)
        drawPmcLinePath(tsbOffsets, colors.tsb, PMC_TSB_STROKE_DP, buffers.linePath)
        if (showChronic28dOverlay && chronic28dOffsets.size >= 2) {
            drawPmcLinePath(
                offsets = chronic28dOffsets,
                color = colors.chronic28d,
                strokeDp = PMC_ATL_STROKE_DP,
                pathBuffer = buffers.linePath,
                pathEffect = buffers.chronicDashEffect
            )
        }
        drawPmcLinePath(atlOffsets, colors.atl, PMC_ATL_STROKE_DP, buffers.linePath)
        drawPmcLinePath(ctlOffsets, colors.ctl, PMC_CTL_STROKE_DP, buffers.linePath)
    } else {
        drawCircle(color = colors.tsb, radius = PMC_DOT_RADIUS_DP.dp.toPx(), center = tsbOffsets.first())
        if (showChronic28dOverlay && chronic28dOffsets.isNotEmpty()) {
            drawCircle(
                color = colors.chronic28d,
                radius = PMC_DOT_RADIUS_DP.dp.toPx(),
                center = chronic28dOffsets.first()
            )
        }
        drawCircle(color = colors.atl, radius = PMC_DOT_RADIUS_DP.dp.toPx(), center = atlOffsets.first())
        drawCircle(color = colors.ctl, radius = PMC_CTL_DOT_RADIUS_DP.dp.toPx(), center = ctlOffsets.first())
    }
}

private fun mapPmcSeries(
    points: List<PmcDailyPoint>,
    geom: PmcCanvasGeometry,
    selector: (PmcDailyPoint) -> Double
): List<Offset> {
    val yMin = geom.yAxisScale.yMin.toDouble()
    val yRange = (geom.yAxisScale.yMax.toDouble() - yMin).coerceAtLeast(1.0)
    val minTs = points.first().dayStartTimestampMs
    val maxTs = points.last().dayStartTimestampMs
    val tsSpan = (maxTs - minTs).coerceAtLeast(1L)
    return points.map { pt ->
        val x = if (points.size == 1 || maxTs == minTs) {
            geom.leftPad + geom.plotW * PMC_HALF
        } else {
            geom.leftPad + ((pt.dayStartTimestampMs - minTs).toDouble() / tsSpan.toDouble()).toFloat() * geom.plotW
        }
        val normY = ((selector(pt) - yMin) / yRange).toFloat().coerceIn(0f, 1f)
        val y = geom.topPad + geom.plotH * (1f - normY)
        Offset(x, y)
    }
}

private fun DrawScope.drawPmcCtlAreaFill(
    points: List<PmcDailyPoint>,
    ctlOffsets: List<Offset>,
    geom: PmcCanvasGeometry,
    ctlColor: Color,
    fillPath: Path
) {
    val zeroY = AthleteMetricsPlotMath.computePmcZeroBaselineY(
        yMin = geom.yAxisScale.yMin,
        yMax = geom.yAxisScale.yMax,
        topPad = geom.topPad,
        plotH = geom.plotH
    )
    if (zeroY > geom.topPad + 1f && points.any { it.ctl > 0.0 }) {
        fillPath.reset()
        fillPath.moveTo(ctlOffsets.first().x, zeroY)
        ctlOffsets.forEach { fillPath.lineTo(it.x, it.y.coerceAtMost(zeroY)) }
        fillPath.lineTo(ctlOffsets.last().x, zeroY)
        fillPath.close()
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(ctlColor.copy(alpha = PMC_CTL_FILL_ALPHA), Color.Transparent),
                startY = geom.topPad,
                endY = zeroY
            )
        )
    }
}

private fun DrawScope.drawPmcLinePath(
    offsets: List<Offset>,
    color: Color,
    strokeDp: Float,
    pathBuffer: Path,
    pathEffect: PathEffect? = null
) {
    pathBuffer.reset()
    pathBuffer.moveTo(offsets.first().x, offsets.first().y)
    for (i in 1 until offsets.size) {
        pathBuffer.lineTo(offsets[i].x, offsets[i].y)
    }
    drawPath(
        path = pathBuffer,
        color = color,
        style = Stroke(
            width = strokeDp.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = pathEffect
        )
    )
}

private fun DrawScope.drawPmcDateLabels(
    points: List<PmcDailyPoint>,
    geom: PmcCanvasGeometry,
    textPaint: android.graphics.Paint,
    locale: java.util.Locale
) {
    val minTs = points.first().dayStartTimestampMs
    val maxTs = points.last().dayStartTimestampMs
    val sampleW = maxOf(
        textPaint.measureText(AthleteMetricsPlotMath.formatShortDate(minTs, locale)),
        textPaint.measureText(AthleteMetricsPlotMath.formatShortDate(maxTs, locale))
    )
    val ticks = computeTimeSeriesXAxisTicks(
        minTs = minTs,
        maxTs = maxTs,
        pointCount = points.size,
        plotW = geom.plotW,
        sampleLabelW = sampleW,
        minGapPx = PMC_TICK_MIN_GAP_DP.dp.toPx(),
        locale = locale
    )
    val yBaseline = size.height - PMC_LABEL_X_DP.dp.toPx()
    for ((frac, label) in ticks) {
        val w = textPaint.measureText(label)
        val maxX = (geom.leftPad + geom.plotW - w).coerceAtLeast(geom.leftPad)
        val x = (geom.leftPad + frac * geom.plotW - w * PMC_HALF).coerceIn(geom.leftPad, maxX)
        drawContext.canvas.nativeCanvas.drawText(label, x, yBaseline, textPaint)
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawPmcScrubOverlay(
    active: PmcDailyPoint,
    points: List<PmcDailyPoint>,
    geom: PmcCanvasGeometry,
    colors: PmcCanvasColors,
    cursorColor: Color,
    tooltipPaint: android.graphics.Paint,
    dashEffect: PathEffect,
    locale: java.util.Locale
) {
    val minTs = points.first().dayStartTimestampMs
    val maxTs = points.last().dayStartTimestampMs
    val tsSpan = (maxTs - minTs).coerceAtLeast(1L)
    val x = if (points.size == 1 || maxTs == minTs) {
        geom.leftPad + geom.plotW * PMC_HALF
    } else {
        geom.leftPad + ((active.dayStartTimestampMs - minTs).toDouble() / tsSpan.toDouble()).toFloat() * geom.plotW
    }
    val yMin = geom.yAxisScale.yMin.toDouble()
    val yRange = (geom.yAxisScale.yMax.toDouble() - yMin).coerceAtLeast(1.0)
    fun yFor(v: Double): Float {
        val norm = ((v - yMin) / yRange).toFloat().coerceIn(0f, 1f)
        return geom.topPad + geom.plotH * (1f - norm)
    }

    drawLine(
        color = cursorColor.copy(alpha = PMC_CURSOR_ALPHA),
        start = Offset(x, geom.topPad),
        end = Offset(x, geom.topPad + geom.plotH),
        strokeWidth = PMC_ZERO_STROKE_DP.dp.toPx(),
        pathEffect = dashEffect
    )
    drawCircle(color = colors.tsb, radius = PMC_CTL_DOT_RADIUS_DP.dp.toPx(), center = Offset(x, yFor(active.tsb)))
    drawCircle(color = colors.atl, radius = PMC_CTL_DOT_RADIUS_DP.dp.toPx(), center = Offset(x, yFor(active.atl)))
    drawCircle(color = colors.ctl, radius = PMC_SCRUB_CTL_DOT_DP.dp.toPx(), center = Offset(x, yFor(active.ctl)))

    val dateStr = AthleteMetricsPlotMath.formatShortDate(active.dayStartTimestampMs, locale)
    val ctlStr = AthleteMetricsPlotMath.safeRoundToIntOrNull(active.ctl)?.toString()
        ?: AthleteMetricsPlotMath.NON_FINITE_FALLBACK
    val atlStr = AthleteMetricsPlotMath.safeRoundToIntOrNull(active.atl)?.toString()
        ?: AthleteMetricsPlotMath.NON_FINITE_FALLBACK
    val tsbStr = AthleteMetricsPlotMath.safeRoundToIntOrNull(active.tsb)?.let { v ->
        if (v > 0) "+$v" else "$v"
    } ?: AthleteMetricsPlotMath.NON_FINITE_FALLBACK
    val tooltip = "$dateStr • CTL $ctlStr • ATL $atlStr • TSB $tsbStr"
    val tooltipW = tooltipPaint.measureText(tooltip)
    val maxTooltipX = (geom.leftPad + geom.plotW - tooltipW).coerceAtLeast(geom.leftPad)
    val tooltipX = (x - tooltipW * PMC_HALF).coerceIn(geom.leftPad, maxTooltipX)
    drawContext.canvas.nativeCanvas.drawText(
        tooltip,
        tooltipX,
        geom.topPad - PMC_TOOLTIP_Y_OFFSET_DP.dp.toPx(),
        tooltipPaint
    )
}

@Preview(showBackground = true, name = "PMC Card - Zero-CTL Negative-TSB Light")
@Composable
private fun PerformanceManagementChartCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        PerformanceManagementChartCard(
            pmcSummary = previewSamplePmcSummary(),
            pmcPlotPoints = previewSamplePmcPoints(),
            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
        )
    }
}

@Preview(showBackground = true, name = "PMC Card - Zero-CTL Negative-TSB Dark AMOLED")
@Composable
private fun PerformanceManagementChartCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PerformanceManagementChartCard(
            pmcSummary = previewSamplePmcSummary(),
            pmcPlotPoints = previewSamplePmcPoints(),
            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
        )
    }
}

@Preview(showBackground = true, name = "PMC Card - Empty Light")
@Composable
private fun PerformanceManagementChartCardEmptyLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        PerformanceManagementChartCard(
            pmcSummary = PmcSummaryResult(),
            pmcPlotPoints = emptyList(),
            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
        )
    }
}

@Preview(showBackground = true, name = "PMC Card - Empty Dark AMOLED")
@Composable
private fun PerformanceManagementChartCardEmptyDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PerformanceManagementChartCard(
            pmcSummary = PmcSummaryResult(),
            pmcPlotPoints = emptyList(),
            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
        )
    }
}

@Suppress("MagicNumber")
private fun previewSamplePmcSummary(): PmcSummaryResult = PmcSummaryResult(
    dailyPoints = emptyList(),
    currentCtl = 7.0,
    currentAtl = 22.7,
    currentTsb = -13.4,
    currentAcwr = null,
    currentRampRate7d = 4.2,
    currentTsbZone = TsbReadinessZone.OPTIMAL_OVERLOAD,
    currentAcwrZone = null,
    isAggressiveRampUp = false
)

@Suppress("MagicNumber")
private fun previewSamplePmcPoints(): List<PmcDailyPoint> {
    val startMs = 1_787_443_200_000L
    val dayMs = 86_400_000L
    val startEpochDay = startMs / dayMs
    return List(90) { day ->
        val ts = startMs + day * dayMs
        val (tss, ctl, atl) = when {
            day < 50 -> Triple(0.0, 0.0, 0.0)
            day == 50 -> Triple(150.0, 3.6, 21.4)
            day < 80 -> {
                val k = day - 50
                Triple(0.0, 3.6 * kotlin.math.exp(-k / 42.0), 21.4 * kotlin.math.exp(-k / 7.0))
            }
            else -> {
                val k = day - 80
                Triple(40.0, 2.0 + k * 0.55, 3.0 + k * 2.1)
            }
        }
        val tsb = ctl - atl
        val chronic28d = if (day < 50) 0.0 else (ctl + atl) / 2.0
        val rawAcwr = if (chronic28d > PowerPhysiologyCalculator.MIN_CHRONIC_LOAD_FOR_RAW_ACWR) {
            atl / chronic28d
        } else {
            null
        }
        val acwr = if (chronic28d >= PowerPhysiologyCalculator.MIN_CHRONIC_LOAD_FOR_ACWR) {
            atl / chronic28d
        } else {
            null
        }
        PmcDailyPoint(
            dayEpochIndex = startEpochDay + day,
            dayStartTimestampMs = ts,
            dailyTss = tss,
            ctl = ctl,
            atl = atl,
            tsb = tsb,
            acwr = acwr,
            rampRate7d = 0.0,
            tsbZone = TsbReadinessZone.OPTIMAL_OVERLOAD,
            acwrZone = PowerPhysiologyCalculator.classifyAcwrZone(acwr),
            isAggressiveRampUp = false,
            chronicLoad28d = chronic28d,
            rawAcwr = rawAcwr
        )
    }
}
