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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor

private val CHART_LEFT_GUTTER = 58.dp
private val CHART_RIGHT_PADDING = 14.dp
private val CHART_TOP_PADDING = 20.dp
private val CHART_BOTTOM_PADDING = 24.dp

/**
 * AMOLED-safe Compose Canvas chart plotting chronological Official Finish Time (for standard
 * presets) or Official Pace / Speed (for Custom distances) with Personal Best highlight
 * (`REQ-REV-020.2`, `ATT-9027`, `Design Guidelines §2.6`).
 */
@Composable
fun RacePerformanceTrendChartCard(
    series: RacePerformanceSeries,
    selectedEntryKey: String?,
    onSelectEntry: (EvaluatedRaceEntry) -> Unit,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val titleRes = when (series.plotMode) {
        RacePerformancePlotMode.OFFICIAL_TIME -> R.string.race_history_chart_time_title
        RacePerformancePlotMode.OFFICIAL_PACE -> R.string.race_history_chart_pace_title
        RacePerformancePlotMode.OFFICIAL_SPEED -> R.string.race_history_chart_speed_title
    }
    val prBadgeLabel = stringResource(R.string.race_history_pr_badge)
    val primaryColor = MaterialTheme.colorScheme.primary
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val epicColors = TTColor.epicBadgeColors()

    val density = LocalDensity.current
    val axisTextSizePx = with(density) { 10.sp.toPx() }
    val badgeTextSizePx = with(density) { 9.5.sp.toPx() }
    val axisPaint = rememberAxisPaint(onSurfaceVariantColor, axisTextSizePx)
    val prTextPaint = rememberAxisPaint(epicColors.onContainer, badgeTextSizePx, bold = true)

    val latestPoints by rememberUpdatedState(series.points)
    val latestOnSelect by rememberUpdatedState(onSelectEntry)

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.race_history_faster_is_higher_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }

            if (series.isEmpty) {
                Text(
                    text = stringResource(R.string.race_history_empty_filter_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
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
                                    if (hit != null) {
                                        latestOnSelect(hit.entry)
                                    }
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
                            leftPad = leftPad,
                            rightPad = rightPad,
                            topPad = topPad,
                            plotH = plotH,
                            yTop = series.yAxisTopLabel,
                            yMid = series.yAxisMidLabel,
                            yBottom = series.yAxisBottomLabel,
                            xStart = series.xAxisStartLabel,
                            xEnd = series.xAxisEndLabel,
                            gridColor = outlineVariantColor,
                            textPaint = axisPaint
                        )

                        val coords = series.points.map { p ->
                            Offset(
                                x = leftPad + p.normalizedX * plotW,
                                y = topPad + (1f - p.normalizedY) * plotH
                            )
                        }

                        if (coords.size >= 2) {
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
                                        primaryColor.copy(alpha = 0.24f),
                                        primaryColor.copy(alpha = 0.02f)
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
                                style = Stroke(
                                    width = 2.5.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }

                        val activeKey = selectedPoint?.entry?.entryKey
                        for (i in series.points.indices) {
                            val pt = series.points[i]
                            val c = coords[i]
                            val isSelected = pt.entry.entryKey == activeKey
                            if (isSelected) {
                                drawCircle(
                                    color = primaryColor.copy(alpha = 0.28f),
                                    radius = 10.dp.toPx(),
                                    center = c
                                )
                            }
                            if (pt.isPr) {
                                drawCircle(color = TTColor.Gold, radius = 6.5.dp.toPx(), center = c)
                                drawCircle(color = surfaceColor, radius = 2.6.dp.toPx(), center = c)
                                drawPrCalloutBadge(
                                    anchor = c,
                                    label = prBadgeLabel,
                                    leftBound = leftPad,
                                    rightBound = size.width - rightPad,
                                    topBound = 2.dp.toPx(),
                                    containerColor = epicColors.container,
                                    borderColor = epicColors.accent,
                                    textPaint = prTextPaint
                                )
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
                }

                if (series.isSinglePoint) {
                    Text(
                        text = stringResource(R.string.race_history_single_race_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(RaceHistoryTestTags.SINGLE_RACE_NOTE)
                    )
                }

                selectedPoint?.let { pt ->
                    SelectedRacePointBanner(
                        entry = pt.entry,
                        primaryValue = if (series.plotMode == RacePerformancePlotMode.OFFICIAL_TIME) {
                            pt.entry.formattedTime
                        } else {
                            pt.entry.formattedPaceOrSpeed
                        },
                        secondaryValue = if (series.plotMode == RacePerformancePlotMode.OFFICIAL_TIME) {
                            pt.entry.formattedPaceOrSpeed.ifBlank { pt.entry.formattedDistance }
                        } else {
                            listOf(pt.entry.formattedDistance, pt.entry.formattedTime)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                        },
                        showPrBadge = pt.isPr,
                        onOpenWorkout = onOpenWorkout
                    )
                }
            }
        }
    }
}

/**
 * AMOLED-safe dual-series Compose Canvas chart plotting Overall and Age-Group placement
 * progression in either Top-% percentile or raw Rank (#) mode (`REQ-REV-020.3`, `ATT-9027`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RacePlacementTrendChartCard(
    series: RacePlacementSeries,
    placementMode: RacePlacementMode,
    onPlacementModeChange: (RacePlacementMode) -> Unit,
    selectedEntryKey: String?,
    onSelectEntry: (EvaluatedRaceEntry) -> Unit,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val overallColor = MaterialTheme.colorScheme.primary
    val ageGroupColor = TelemetryGraphColor.TEAL.resolveColor(MaterialTheme.colorScheme)
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    val density = LocalDensity.current
    val axisTextSizePx = with(density) { 10.sp.toPx() }
    val axisPaint = rememberAxisPaint(onSurfaceVariantColor, axisTextSizePx)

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.race_history_chart_placement_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.race_history_better_is_higher_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Binary mode switcher: Top % vs Rank # (Design Guidelines §1.1, harmonized with Races palette)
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

            // Compact legend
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
                val emptyRes = if (placementMode == RacePlacementMode.PERCENTILE && series.omittedMissingDenominatorCount > 0) {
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
                                    if (hit != null) {
                                        latestOnSelect(hit.entry)
                                    }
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
                            leftPad = leftPad,
                            rightPad = rightPad,
                            topPad = topPad,
                            plotH = plotH,
                            yTop = series.yAxisTopLabel,
                            yMid = series.yAxisMidLabel,
                            yBottom = series.yAxisBottomLabel,
                            xStart = series.xAxisStartLabel,
                            xEnd = series.xAxisEndLabel,
                            gridColor = outlineVariantColor,
                            textPaint = axisPaint
                        )

                        val activeKey = selectedEntry?.entryKey
                        drawPlacementPolylineAndMarkers(
                            points = series.overallPoints,
                            lineColor = overallColor,
                            surfaceColor = surfaceColor,
                            selectedEntryKey = activeKey,
                            dashed = false,
                            leftPad = leftPad,
                            topPad = topPad,
                            plotW = plotW,
                            plotH = plotH
                        )
                        drawPlacementPolylineAndMarkers(
                            points = series.ageGroupPoints,
                            lineColor = ageGroupColor,
                            surfaceColor = surfaceColor,
                            selectedEntryKey = activeKey,
                            dashed = true,
                            leftPad = leftPad,
                            topPad = topPad,
                            plotW = plotW,
                            plotH = plotH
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

@Composable
private fun formatPlacementSummary(
    prefix: String,
    place: Int?,
    total: Int?,
    pct: Double?
): String? {
    if (place == null) return null
    val rankPart = if (total != null && total >= place) {
        stringResource(R.string.race_history_rank_of_format, place, total)
    } else {
        stringResource(R.string.race_history_rank_format, place)
    }
    val pctPart = pct?.let {
        " (${stringResource(R.string.race_history_top_percent_format, it)})"
    }.orEmpty()
    return "$prefix $rankPart$pctPart"
}

@Composable
private fun ChartSeriesLegendItem(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun SelectedRacePointBanner(
    entry: EvaluatedRaceEntry,
    primaryValue: String,
    secondaryValue: String,
    showPrBadge: Boolean,
    onOpenWorkout: (Long) -> Unit
) {
    val epicColors = TTColor.epicBadgeColors()
    val linkedId = entry.workoutId
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(RaceHistoryTestTags.SELECTED_POINT_DETAIL)
            .then(
                if (linkedId != null) Modifier.clickable { onOpenWorkout(linkedId) } else Modifier
            ),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = entry.eventName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (showPrBadge) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = epicColors.container,
                            border = BorderStroke(0.75.dp, epicColors.accent.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.EmojiEvents,
                                    contentDescription = null,
                                    tint = epicColors.accent,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = stringResource(R.string.race_history_pr_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = epicColors.onContainer,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                Text(
                    text = primaryValue,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOf(entry.displayDate, secondaryValue)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (linkedId != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.race_history_open_workout),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberAxisPaint(
    color: Color,
    textSizePx: Float,
    bold: Boolean = false
): android.graphics.Paint {
    val argb = color.toArgb()
    return remember(argb, textSizePx, bold) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            this.color = argb
            textSize = textSizePx
            typeface = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
    }
}

private fun DrawScope.drawGridAndAxes(
    leftPad: Float,
    rightPad: Float,
    topPad: Float,
    plotH: Float,
    yTop: String,
    yMid: String,
    yBottom: String,
    xStart: String,
    xEnd: String,
    gridColor: Color,
    textPaint: android.graphics.Paint
) {
    val strokePx = 1.dp.toPx()
    val plotRight = size.width - rightPad
    val midY = topPad + plotH * 0.5f
    val bottomY = topPad + plotH

    drawLine(gridColor.copy(alpha = 0.4f), Offset(leftPad, topPad), Offset(plotRight, topPad), strokePx)
    drawLine(
        color = gridColor.copy(alpha = 0.25f),
        start = Offset(leftPad, midY),
        end = Offset(plotRight, midY),
        strokeWidth = strokePx,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
    )
    drawLine(gridColor.copy(alpha = 0.4f), Offset(leftPad, bottomY), Offset(plotRight, bottomY), strokePx)

    val textOffset = textPaint.textSize * 0.35f
    drawContext.canvas.nativeCanvas.apply {
        if (yTop.isNotEmpty()) {
            drawText(yTop, 2.dp.toPx(), topPad + textOffset, textPaint)
        }
        if (yMid.isNotEmpty()) {
            drawText(yMid, 2.dp.toPx(), midY + textOffset, textPaint)
        }
        if (yBottom.isNotEmpty()) {
            drawText(yBottom, 2.dp.toPx(), bottomY + textOffset, textPaint)
        }
        val xBaseline = size.height - 4.dp.toPx()
        if (xStart.isNotEmpty()) {
            drawText(xStart, leftPad, xBaseline, textPaint)
        }
        if (xEnd.isNotEmpty()) {
            val endWidth = textPaint.measureText(xEnd)
            drawText(xEnd, (plotRight - endWidth).coerceAtLeast(leftPad), xBaseline, textPaint)
        }
    }
}

private fun DrawScope.drawPrCalloutBadge(
    anchor: Offset,
    label: String,
    leftBound: Float,
    rightBound: Float,
    topBound: Float,
    containerColor: Color,
    borderColor: Color,
    textPaint: android.graphics.Paint
) {
    val padH = 5.dp.toPx()
    val padV = 2.dp.toPx()
    val textW = textPaint.measureText(label)
    val badgeW = textW + padH * 2f
    val badgeH = textPaint.textSize + padV * 2f
    val desiredLeft = (anchor.x - badgeW / 2f).coerceIn(leftBound, (rightBound - badgeW).coerceAtLeast(leftBound))
    val aboveTop = anchor.y - 10.dp.toPx() - badgeH
    val badgeTop = if (aboveTop >= topBound) aboveTop else anchor.y + 10.dp.toPx()

    drawRoundRect(
        color = containerColor,
        topLeft = Offset(desiredLeft, badgeTop),
        size = Size(badgeW, badgeH),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
    )
    drawRoundRect(
        color = borderColor.copy(alpha = TTAlpha.Medium),
        topLeft = Offset(desiredLeft, badgeTop),
        size = Size(badgeW, badgeH),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
        style = Stroke(width = 1.dp.toPx())
    )
    drawContext.canvas.nativeCanvas.drawText(
        label,
        desiredLeft + padH,
        badgeTop + badgeH - padV - 1.dp.toPx(),
        textPaint
    )
}

private fun DrawScope.drawPlacementPolylineAndMarkers(
    points: List<RacePlacementPoint>,
    lineColor: Color,
    surfaceColor: Color,
    selectedEntryKey: String?,
    dashed: Boolean,
    leftPad: Float,
    topPad: Float,
    plotW: Float,
    plotH: Float
) {
    if (points.isEmpty()) return
    val coords = points.map { p ->
        Offset(
            x = leftPad + p.normalizedX * plotW,
            y = topPad + (1f - p.normalizedY) * plotH
        )
    }

    if (coords.size >= 2) {
        val path = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(
                width = 2.4.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 6f), 0f) else null
            )
        )
    }

    for (i in points.indices) {
        val pt = points[i]
        val c = coords[i]
        val isSelected = pt.entry.entryKey == selectedEntryKey
        if (isSelected) {
            drawCircle(color = lineColor.copy(alpha = 0.28f), radius = 9.5.dp.toPx(), center = c)
        }
        if (pt.isPodium) {
            drawCircle(color = TTColor.Gold, radius = 6.dp.toPx(), center = c)
            drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = c)
        } else {
            drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = c)
            drawCircle(color = surfaceColor, radius = 2.dp.toPx(), center = c)
        }
    }
}

// --- PREVIEWS (Design Guidelines §4: Light, Dark & AMOLED) ---

private fun previewSampleEvaluation(): RaceHistoryEvaluation {
    val results = listOf(
        RaceResult(
            id = 1L,
            workoutId = 101L,
            bSport = "RUN",
            raceDate = "2024-04-14",
            eventName = "Spring City 10K",
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_610_000L, // 43:30
            placeOverall = 92,
            totalFinishers = 600,
            ageGroup = "M40",
            placeAgeGroup = 14,
            totalAgeGroupFinishers = 90
        ),
        RaceResult(
            id = 2L,
            workoutId = 102L,
            bSport = "RUN",
            raceDate = "2025-05-11",
            eventName = "Riverfront 10K",
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_475_000L, // 41:15
            placeOverall = 48,
            totalFinishers = 650,
            ageGroup = "M40",
            placeAgeGroup = 6,
            totalAgeGroupFinishers = 95
        ),
        RaceResult(
            id = 3L,
            workoutId = 103L,
            bSport = "RUN",
            raceDate = "2026-10-18",
            eventName = "Autumn Championship 10K",
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_382_000L, // 39:42 PR
            placeOverall = 21,
            totalFinishers = 720,
            ageGroup = "M40",
            placeAgeGroup = 2,
            totalAgeGroupFinishers = 105
        )
    )
    return RaceHistoryEvaluator.evaluate(
        raceResults = results,
        workouts = emptyList(),
        selectedSport = RaceSportType.RUN,
        selectedBucket = RaceDistanceBucket.CAT_10K,
        placementMode = RacePlacementMode.PERCENTILE,
        unit = MyUnits.METRIC
    )
}

@Preview(name = "Race Charts Light", showBackground = true)
@Preview(name = "Race Charts Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRaceHistoryCharts() {
    val eval = previewSampleEvaluation()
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
                    onOpenWorkout = {}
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
    val eval = previewSampleEvaluation()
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
                    onOpenWorkout = {}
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
