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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import java.util.Locale

private val CHART_LEFT_GUTTER = 58.dp
private val CHART_RIGHT_PADDING = 14.dp
private val CHART_TOP_PADDING = 20.dp
private val CHART_BOTTOM_PADDING = 24.dp
private const val PERF_GRADIENT_TOP_ALPHA = 0.24f
private const val PERF_GRADIENT_BOTTOM_ALPHA = 0.02f
private const val PERF_SELECTED_HALO_ALPHA = 0.28f

/**
 * AMOLED-safe Compose Canvas chart plotting chronological Official Finish Time (or Triathlon leg
 * split times) for standard presets or Official Pace / Speed for Custom distances, with adaptive
 * multi-year X-axis ticks, Gold PB callout, and selected-race detail card
 * (`REQ-REV-020.2`, `REQ-REV-027.3`, `ATT-9027`, `ATT-10738`, `Design Guidelines §2.6`).
 */
@Composable
fun RacePerformanceTrendChartCard(
    series: RacePerformanceSeries,
    selectedEntryKey: String?,
    onSelectEntry: (EvaluatedRaceEntry) -> Unit,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
    supportsTriathlonSplitTrends: Boolean = false,
    selectedTriathlonDiscipline: TriathlonTrendDiscipline = TriathlonTrendDiscipline.TOTAL,
    onSelectTriathlonDiscipline: (TriathlonTrendDiscipline) -> Unit = {},
    locale: Locale = Locale.getDefault()
) {
    val titleRes = when (series.plotMode) {
        RacePerformancePlotMode.OFFICIAL_TIME -> R.string.race_history_chart_time_title
        RacePerformancePlotMode.OFFICIAL_PACE -> R.string.race_history_chart_pace_title
        RacePerformancePlotMode.OFFICIAL_SPEED -> R.string.race_history_chart_speed_title
    }
    val selectedPoint = remember(series.points, selectedEntryKey) {
        series.points.firstOrNull { it.entry.entryKey == selectedEntryKey }
            ?: series.points.firstOrNull { it.isPr }
            ?: series.points.lastOrNull()
    }

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(RaceHistoryTestTags.PERFORMANCE_CHART_CARD),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ChartCardHeaderRow(
                title = stringResource(titleRes),
                hint = stringResource(R.string.race_history_faster_is_higher_hint)
            )
            if (supportsTriathlonSplitTrends) {
                TriathlonDisciplineSelectorRow(
                    selected = selectedTriathlonDiscipline,
                    onSelect = onSelectTriathlonDiscipline
                )
            }
            if (series.isEmpty) {
                PerformanceEmptyStateText(
                    isEmptyTriLeg = supportsTriathlonSplitTrends &&
                        selectedTriathlonDiscipline != TriathlonTrendDiscipline.TOTAL
                )
            } else {
                RacePerformancePopulatedContent(
                    series = series,
                    selectedPoint = selectedPoint,
                    onSelectEntry = onSelectEntry,
                    onOpenWorkout = onOpenWorkout,
                    locale = locale
                )
            }
        }
    }
}

@Composable
private fun RacePerformancePopulatedContent(
    series: RacePerformanceSeries,
    selectedPoint: RacePerformancePoint?,
    onSelectEntry: (EvaluatedRaceEntry) -> Unit,
    onOpenWorkout: (Long) -> Unit,
    locale: Locale
) {
    RacePerformanceCanvas(
        series = series,
        selectedEntryKey = selectedPoint?.entry?.entryKey,
        onSelectEntry = onSelectEntry,
        locale = locale
    )
    if (series.isSinglePoint) {
        Text(
            text = stringResource(R.string.race_history_single_race_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(RaceHistoryTestTags.SINGLE_RACE_NOTE)
        )
    }
    selectedPoint?.let { pt ->
        PerformanceSelectedPointCallout(
            series = series,
            point = pt,
            onOpenWorkout = onOpenWorkout
        )
    }
}

@Composable
private fun ChartCardHeaderRow(title: String, hint: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun PerformanceEmptyStateText(isEmptyTriLeg: Boolean) {
    Text(
        text = stringResource(
            if (isEmptyTriLeg) {
                R.string.race_history_tri_split_empty_hint
            } else {
                R.string.race_history_empty_filter_hint
            }
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(vertical = 12.dp)
            .then(
                if (isEmptyTriLeg) {
                    Modifier.testTag(RaceHistoryTestTags.TRIATHLON_SPLIT_EMPTY_HINT)
                } else {
                    Modifier
                }
            )
    )
}

@Suppress("LongMethod")
@Composable
private fun RacePerformanceCanvas(
    series: RacePerformanceSeries,
    selectedEntryKey: String?,
    onSelectEntry: (EvaluatedRaceEntry) -> Unit,
    locale: Locale
) {
    val prBadgeLabel = stringResource(R.string.race_history_pr_badge)
    val primaryColor = MaterialTheme.colorScheme.primary
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val epicColors = TTColor.epicBadgeColors()

    val density = LocalDensity.current
    val axisPaint = rememberAxisPaint(onSurfaceVariantColor, with(density) { 10.sp.toPx() })
    val prTextPaint = rememberAxisPaint(epicColors.onContainer, with(density) { 9.5.sp.toPx() }, bold = true)
    val latestPoints by rememberUpdatedState(series.points)
    val latestOnSelect by rememberUpdatedState(onSelectEntry)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag(RaceHistoryTestTags.PERFORMANCE_CHART_CANVAS)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val leftPx = CHART_LEFT_GUTTER.toPx()
                        val rightPx = CHART_RIGHT_PADDING.toPx()
                        val topPx = CHART_TOP_PADDING.toPx()
                        val bottomPx = CHART_BOTTOM_PADDING.toPx()
                        val hit = RaceHistoryEvaluator.findNearestNormalizedPoint(
                            points = latestPoints,
                            normalizedX = { it.normalizedX },
                            normalizedY = { it.normalizedY },
                            touchX = offset.x - leftPx,
                            touchY = offset.y - topPx,
                            plotWidthPx = (size.width - leftPx - rightPx).coerceAtLeast(1f),
                            plotHeightPx = (size.height - topPx - bottomPx).coerceAtLeast(1f),
                            maxDistancePx = 40.dp.toPx()
                        )
                        if (hit != null) latestOnSelect(hit.entry)
                    }
                }
        ) {
            val leftPad = CHART_LEFT_GUTTER.toPx()
            val rightPad = CHART_RIGHT_PADDING.toPx()
            val topPad = CHART_TOP_PADDING.toPx()
            val bottomPad = CHART_BOTTOM_PADDING.toPx()
            val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
            val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

            drawGridAndAxes(
                spec = ChartAxesSpec(
                    leftPad = leftPad,
                    rightPad = rightPad,
                    topPad = topPad,
                    plotH = plotH,
                    yTop = series.yAxisTopLabel,
                    yMid = series.yAxisMidLabel,
                    yBottom = series.yAxisBottomLabel,
                    xStartFallback = series.xAxisStartLabel,
                    xEndFallback = series.xAxisEndLabel,
                    xTicks = series.xAxisTicks,
                    minEpochSec = series.minEpochSec,
                    maxEpochSec = series.maxEpochSec,
                    pointCount = series.points.size,
                    locale = locale
                ),
                gridColor = outlineVariantColor,
                textPaint = axisPaint
            )

            val coords = series.points.map { p ->
                Offset(x = leftPad + p.normalizedX * plotW, y = topPad + (1f - p.normalizedY) * plotH)
            }
            drawPerformanceLineAndFill(coords, topPad, plotH, primaryColor)
            drawPerformancePointMarkers(
                points = series.points,
                coords = coords,
                activeKey = selectedEntryKey,
                primaryColor = primaryColor,
                outlineVariantColor = outlineVariantColor,
                surfaceColor = surfaceColor,
                prBadgeLabel = prBadgeLabel,
                badgeStyle = PrBadgeStyle(
                    leftBound = leftPad,
                    rightBound = size.width - rightPad,
                    topBound = 2.dp.toPx(),
                    containerColor = epicColors.container,
                    borderColor = epicColors.accent,
                    textPaint = prTextPaint
                )
            )
        }
    }
}

private fun DrawScope.drawPerformanceLineAndFill(
    coords: List<Offset>,
    topPad: Float,
    plotH: Float,
    primaryColor: Color
) {
    if (coords.size < 2) return
    val fillPath = Path().apply {
        moveTo(coords.first().x, coords.first().y)
        for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
        lineTo(coords.last().x, topPad + plotH)
        lineTo(coords.first().x, topPad + plotH)
        close()
    }
    drawPath(
        path = fillPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                primaryColor.copy(alpha = PERF_GRADIENT_TOP_ALPHA),
                primaryColor.copy(alpha = PERF_GRADIENT_BOTTOM_ALPHA)
            ),
            startY = topPad,
            endY = topPad + plotH
        )
    )
    val linePath = Path().apply {
        moveTo(coords.first().x, coords.first().y)
        for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
    }
    drawPath(
        path = linePath,
        color = primaryColor,
        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

@Suppress("LongParameterList")
private fun DrawScope.drawPerformancePointMarkers(
    points: List<RacePerformancePoint>,
    coords: List<Offset>,
    activeKey: String?,
    primaryColor: Color,
    outlineVariantColor: Color,
    surfaceColor: Color,
    prBadgeLabel: String,
    badgeStyle: PrBadgeStyle
) {
    for (i in points.indices) {
        val pt = points[i]
        val c = coords[i]
        if (pt.entry.entryKey == activeKey) {
            drawCircle(color = primaryColor.copy(alpha = PERF_SELECTED_HALO_ALPHA), radius = 10.dp.toPx(), center = c)
        }
        if (pt.isPr) {
            drawCircle(color = TTColor.Gold, radius = 6.5.dp.toPx(), center = c)
            drawCircle(color = surfaceColor, radius = 2.6.dp.toPx(), center = c)
            drawPrCalloutBadge(anchor = c, label = prBadgeLabel, style = badgeStyle)
        } else if (pt.isClampedOutlier) {
            drawCircle(
                color = outlineVariantColor,
                radius = 6.dp.toPx(),
                center = c,
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(color = primaryColor, radius = 4.dp.toPx(), center = c)
            drawCircle(color = surfaceColor, radius = 1.8.dp.toPx(), center = c)
        } else {
            drawCircle(color = primaryColor, radius = 4.5.dp.toPx(), center = c)
            drawCircle(color = surfaceColor, radius = 2.dp.toPx(), center = c)
        }
    }
}

@Composable
private fun PerformanceSelectedPointCallout(
    series: RacePerformanceSeries,
    point: RacePerformancePoint,
    onOpenWorkout: (Long) -> Unit
) {
    val isTriathlonLeg = series.triathlonDiscipline != TriathlonTrendDiscipline.TOTAL
    val primaryValue = if (isTriathlonLeg) {
        val legLabel = stringResource(triathlonDisciplineLabelRes(series.triathlonDiscipline))
        listOf("$legLabel ${point.formattedMetricTime}", point.formattedLegPaceOrSpeed)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    } else if (series.plotMode == RacePerformancePlotMode.OFFICIAL_TIME) {
        point.entry.formattedTime
    } else {
        point.entry.formattedPaceOrSpeed
    }
    val secondaryValue = if (isTriathlonLeg) {
        val totalPart = point.entry.formattedTime
            .takeIf { it.isNotBlank() && it != "--" }
            ?.let { stringResource(R.string.race_history_tri_callout_total_format, it) }
        totalPart ?: point.entry.formattedDistance
    } else if (series.plotMode == RacePerformancePlotMode.OFFICIAL_TIME) {
        point.entry.formattedPaceOrSpeed.ifBlank { point.entry.formattedDistance }
    } else {
        listOf(point.entry.formattedDistance, point.entry.formattedTime)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }
    val calloutSplits = point.entry.triathlonSplits.takeIf {
        point.entry.sportType == RaceSportType.TRIATHLON &&
            RaceHistoryChartMath.hasMainLegSplitTime(it)
    }

    SelectedRacePointBanner(
        entry = point.entry,
        primaryValue = primaryValue,
        secondaryValue = secondaryValue,
        showPrBadge = point.isPr,
        onOpenWorkout = onOpenWorkout,
        triathlonSplits = calloutSplits,
        highlightedTriathlonLegKey = series.triathlonDiscipline.legKeyOrNull()
    )
}

/**
 * AMOLED-safe dual-series Compose Canvas chart plotting Overall and Age-Group placement
 * progression in either Top-% percentile or raw Rank (#) mode (`REQ-REV-020.3`, `ATT-9027`, `ATT-10738`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongMethod")
@Composable
fun RacePlacementTrendChartCard(
    series: RacePlacementSeries,
    placementMode: RacePlacementMode,
    onPlacementModeChange: (RacePlacementMode) -> Unit,
    selectedEntryKey: String?,
    onSelectEntry: (EvaluatedRaceEntry) -> Unit,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
    locale: Locale = Locale.getDefault()
) {
    val overallColor = MaterialTheme.colorScheme.primary
    val ageGroupColor = TelemetryGraphColor.TEAL.resolveColor(MaterialTheme.colorScheme)
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    val density = LocalDensity.current
    val axisPaint = rememberAxisPaint(onSurfaceVariantColor, with(density) { 10.sp.toPx() })

    val allCombinedPoints = remember(series.overallPoints, series.ageGroupPoints) {
        series.overallPoints + series.ageGroupPoints
    }
    val latestCombinedPoints by rememberUpdatedState(allCombinedPoints)
    val latestOnSelect by rememberUpdatedState(onSelectEntry)

    val selectedEntry = remember(allCombinedPoints, selectedEntryKey) {
        allCombinedPoints.firstOrNull { it.entry.entryKey == selectedEntryKey }?.entry
            ?: allCombinedPoints.lastOrNull()?.entry
    }

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(RaceHistoryTestTags.PLACEMENT_CHART_CARD),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ChartCardHeaderRow(
                title = stringResource(R.string.race_history_chart_placement_title),
                hint = stringResource(R.string.race_history_better_is_higher_hint)
            )

            val placementSegmentedColors = SegmentedButtonDefaults.colors(
                activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                inactiveContainerColor = MaterialTheme.colorScheme.surface,
                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                activeBorderColor = MaterialTheme.colorScheme.outlineVariant,
                inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            ) {
                SegmentedButton(
                    selected = placementMode == RacePlacementMode.PERCENTILE,
                    onClick = { onPlacementModeChange(RacePlacementMode.PERCENTILE) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    colors = placementSegmentedColors,
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag(RaceHistoryTestTags.PLACEMENT_MODE_PERCENTILE)
                ) {
                    Text(
                        text = stringResource(R.string.race_history_placement_mode_percentile),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SegmentedButton(
                    selected = placementMode == RacePlacementMode.RANK,
                    onClick = { onPlacementModeChange(RacePlacementMode.RANK) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    colors = placementSegmentedColors,
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag(RaceHistoryTestTags.PLACEMENT_MODE_RANK)
                ) {
                    Text(
                        text = stringResource(R.string.race_history_placement_mode_rank),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChartSeriesLegendItem(
                    color = overallColor,
                    label = stringResource(R.string.race_history_series_overall)
                )
                ChartSeriesLegendItem(
                    color = ageGroupColor,
                    label = stringResource(R.string.race_history_series_age_group)
                )
            }

            if (series.isEmpty) {
                val missingPctData = placementMode == RacePlacementMode.PERCENTILE &&
                    series.omittedMissingDenominatorCount > 0
                val emptyRes = if (missingPctData) {
                    R.string.race_history_no_percentile_data
                } else {
                    R.string.race_history_no_placement_data
                }
                Text(
                    text = stringResource(emptyRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(168.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(RaceHistoryTestTags.PLACEMENT_CHART_CANVAS)
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val leftPx = CHART_LEFT_GUTTER.toPx()
                                    val rightPx = CHART_RIGHT_PADDING.toPx()
                                    val topPx = CHART_TOP_PADDING.toPx()
                                    val bottomPx = CHART_BOTTOM_PADDING.toPx()
                                    val hit = RaceHistoryEvaluator.findNearestNormalizedPoint(
                                        points = latestCombinedPoints,
                                        normalizedX = { it.normalizedX },
                                        normalizedY = { it.normalizedY },
                                        touchX = offset.x - leftPx,
                                        touchY = offset.y - topPx,
                                        plotWidthPx = (size.width - leftPx - rightPx).coerceAtLeast(1f),
                                        plotHeightPx = (size.height - topPx - bottomPx).coerceAtLeast(1f),
                                        maxDistancePx = 40.dp.toPx()
                                    )
                                    if (hit != null) latestOnSelect(hit.entry)
                                }
                            }
                    ) {
                        val leftPad = CHART_LEFT_GUTTER.toPx()
                        val rightPad = CHART_RIGHT_PADDING.toPx()
                        val topPad = CHART_TOP_PADDING.toPx()
                        val bottomPad = CHART_BOTTOM_PADDING.toPx()
                        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                        drawGridAndAxes(
                            spec = ChartAxesSpec(
                                leftPad = leftPad,
                                rightPad = rightPad,
                                topPad = topPad,
                                plotH = plotH,
                                yTop = series.yAxisTopLabel,
                                yMid = series.yAxisMidLabel,
                                yBottom = series.yAxisBottomLabel,
                                xStartFallback = series.xAxisStartLabel,
                                xEndFallback = series.xAxisEndLabel,
                                xTicks = series.xAxisTicks,
                                minEpochSec = series.minEpochSec,
                                maxEpochSec = series.maxEpochSec,
                                pointCount = series.totalUniqueRaceCount,
                                locale = locale
                            ),
                            gridColor = outlineVariantColor,
                            textPaint = axisPaint
                        )

                        val bounds = ChartPlotBounds(leftPad, topPad, plotW, plotH)
                        val activeKey = selectedEntry?.entryKey
                        drawPlacementPolylineAndMarkers(
                            points = series.overallPoints,
                            lineColor = overallColor,
                            surfaceColor = surfaceColor,
                            selectedEntryKey = activeKey,
                            dashed = false,
                            bounds = bounds
                        )
                        drawPlacementPolylineAndMarkers(
                            points = series.ageGroupPoints,
                            lineColor = ageGroupColor,
                            surfaceColor = surfaceColor,
                            selectedEntryKey = activeKey,
                            dashed = true,
                            bounds = bounds
                        )
                    }
                }

                if (series.omittedMissingDenominatorCount > 0 && placementMode == RacePlacementMode.PERCENTILE) {
                    Text(
                        text = stringResource(
                            R.string.race_history_omitted_denominators_note,
                            series.omittedMissingDenominatorCount
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(RaceHistoryTestTags.OMITTED_DENOMINATORS_NOTE)
                    )
                }

                selectedEntry?.let { entry ->
                    val overallSummary = formatPlacementSummary(
                        prefix = stringResource(R.string.race_history_series_overall),
                        place = entry.placeOverall,
                        total = entry.totalFinishers,
                        pct = entry.overallPercentilePct
                    )
                    val agSummary = formatPlacementSummary(
                        prefix = entry.ageGroup ?: stringResource(R.string.race_history_series_age_group),
                        place = entry.placeAgeGroup,
                        total = entry.totalAgeGroupFinishers,
                        pct = entry.ageGroupPercentilePct
                    )
                    val primaryText = listOfNotNull(overallSummary, agSummary).joinToString("\n")
                    SelectedRacePointBanner(
                        entry = entry,
                        primaryValue = primaryText.ifEmpty { "--" },
                        secondaryValue = listOf(entry.formattedTime, entry.formattedPaceOrSpeed)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        showPrBadge = entry.isPr,
                        onOpenWorkout = onOpenWorkout
                    )
                }
            }
        }
    }
}

// --- PREVIEWS (Design Guidelines §4: Light, Dark & AMOLED) ---

@Suppress("LongParameterList", "MagicNumber")
private fun previewTriRace(
    id: Long,
    date: String,
    name: String,
    totalMs: Long,
    place: Int,
    finishers: Int,
    swimMs: Long,
    bikeMs: Long,
    runMs: Long
): RaceResult = RaceResult(
    id = id,
    workoutId = 100L + id,
    bSport = RaceSportType.TRIATHLON.storageKey,
    raceDate = date,
    eventName = name,
    distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
    officialDistanceM = RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M,
    officialTimeMs = totalMs,
    placeOverall = place,
    totalFinishers = finishers,
    ageGroup = "M35",
    placeAgeGroup = place / 8,
    totalAgeGroupFinishers = finishers / 7,
    triathlonSplits = TriathlonSplits(swimTimeMs = swimMs, bikeTimeMs = bikeMs, runTimeMs = runMs)
)

@Suppress("MagicNumber")
private fun previewSampleTriathlonEvaluation(): RaceHistoryEvaluation = RaceHistoryEvaluator.evaluate(
    raceResults = listOf(
        previewTriRace(
            1L, "2007-06-24", "Ironman Switzerland (2007)", 37_800_000L, 420, 1_800,
            3_960_000L, 19_200_000L, 13_800_000L
        ),
        previewTriRace(
            2L, "2010-07-18", "Challenge Roth (2010)", 35_400_000L, 280, 2_400,
            3_660_000L, 18_120_000L, 12_960_000L
        ),
        previewTriRace(
            3L, "2013-07-14", "Challenge Roth (2013)", 34_620_000L, 195, 2_600,
            3_540_000L, 17_820_000L, 12_600_000L
        )
    ),
    workouts = emptyList(),
    selectedSport = RaceSportType.TRIATHLON,
    selectedBucket = RaceDistanceBucket.CAT_TRI_FULL,
    placementMode = RacePlacementMode.PERCENTILE,
    unit = MyUnits.METRIC,
    triathlonDiscipline = TriathlonTrendDiscipline.BIKE
)

@Preview(name = "Race Charts Light", showBackground = true)
@Preview(name = "Race Charts Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRaceHistoryCharts() {
    val eval = previewSampleTriathlonEvaluation()
    ATrainingTrackerTheme {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RacePerformanceTrendChartCard(
                    series = eval.performanceSeries,
                    selectedEntryKey = eval.performanceSeries.prEntryKey,
                    onSelectEntry = {},
                    onOpenWorkout = {},
                    supportsTriathlonSplitTrends = eval.supportsTriathlonSplitTrends,
                    selectedTriathlonDiscipline = eval.selectedTriathlonDiscipline,
                    onSelectTriathlonDiscipline = {}
                )
                HorizontalDivider()
                RacePlacementTrendChartCard(
                    series = eval.placementSeries,
                    placementMode = RacePlacementMode.PERCENTILE,
                    onPlacementModeChange = {},
                    selectedEntryKey = eval.performanceSeries.prEntryKey,
                    onSelectEntry = {},
                    onOpenWorkout = {}
                )
            }
        }
    }
}

@Preview(name = "Race Charts AMOLED", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRaceHistoryChartsAmoled() {
    val eval = previewSampleTriathlonEvaluation()
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RacePerformanceTrendChartCard(
                    series = eval.performanceSeries,
                    selectedEntryKey = eval.performanceSeries.prEntryKey,
                    onSelectEntry = {},
                    onOpenWorkout = {},
                    supportsTriathlonSplitTrends = eval.supportsTriathlonSplitTrends,
                    selectedTriathlonDiscipline = eval.selectedTriathlonDiscipline,
                    onSelectTriathlonDiscipline = {}
                )
                RacePlacementTrendChartCard(
                    series = eval.placementSeries,
                    placementMode = RacePlacementMode.RANK,
                    onPlacementModeChange = {},
                    selectedEntryKey = eval.performanceSeries.prEntryKey,
                    onSelectEntry = {},
                    onOpenWorkout = {}
                )
            }
        }
    }
}
