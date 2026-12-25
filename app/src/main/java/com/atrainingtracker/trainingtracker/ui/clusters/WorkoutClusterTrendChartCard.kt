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

package com.atrainingtracker.trainingtracker.ui.clusters

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private const val SECONDS_PER_DAY = 86400L
private const val DAYS_PER_YEAR = 365
private const val THREE_YEARS_DAYS = 3 * DAYS_PER_YEAR
private const val MIN_TREND_POINTS = 2
private const val DENSE_POINTS_THRESHOLD = 20
private const val CARD_SURFACE_ALPHA = 0.5f
private const val GRIDLINE_ALPHA = 0.35f
private const val DASH_LINE_ALPHA = 0.8f
private const val FILL_TOP_ALPHA = 0.25f
private const val FILL_BOTTOM_ALPHA = 0.02f
private const val SELECTED_HALO_ALPHA = 0.3f
private const val OUTLIER_POINT_ALPHA = 0.7f
private const val AVG_BADGE_ALPHA = 0.92f
private const val CHART_HEIGHT_DP = 150
private const val LEFT_GUTTER_DP = 48
private const val RIGHT_PAD_DP = 12
private const val TOP_PAD_DP = 16
private const val BOTTOM_PAD_DP = 24
private const val TAP_TOLERANCE_DP = 36
private const val DASH_ON_PX = 12f
private const val DASH_OFF_PX = 8f
private const val AXIS_TEXT_SIZE_SP = 10
private const val DASH_STROKE_DP = 1.5f
private const val LINE_STROKE_DP = 2.5f
private const val OUTLIER_STROKE_DP = 1.5f
private const val SELECTED_HALO_RADIUS_DP = 9f
private const val SELECTED_OUTER_RADIUS_DP = 5f
private const val SELECTED_INNER_RADIUS_DP = 2.5f
private const val PR_OUTER_RADIUS_DP = 6f
private const val DENSE_POINT_RADIUS_DP = 2f
private const val REGULAR_POINT_RADIUS_DP = 4f
private const val DENSE_INNER_RADIUS_DP = 1f
private const val REGULAR_INNER_RADIUS_DP = 1.8f
private const val OUTLIER_RING_DELTA_DP = 1.5f

/**
 * Time-range filter options for workout cluster trend charts (REQ-UI-490.3).
 */
enum class ClusterTrendTimeRange(val stringResId: Int, val spanDays: Int?) {
    ALL(R.string.cluster_trend_range_all, null),
    THREE_YEARS(R.string.cluster_trend_range_3y, THREE_YEARS_DAYS),
    ONE_YEAR(R.string.cluster_trend_range_1y, DAYS_PER_YEAR)
}

/**
 * Historical duration and speed/pace progression trend chart for Workout Clusters (REQ-SET-078, REQ-UI-490).
 * Uses `pointerInput(Unit)` + `rememberUpdatedState` (§2.2) and `drawWithCache` to avoid per-frame allocations.
 */
@Composable
fun WorkoutClusterTrendChartCard(
    workouts: List<WorkoutData>,
    sportType: BSportType,
    onSelectWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedMode by rememberSaveable { mutableStateOf(ClusterTrendMetricMode.DURATION) }
    var selectedTimeRange by rememberSaveable { mutableStateOf(ClusterTrendTimeRange.ALL) }

    val filteredWorkouts = remember(workouts, selectedTimeRange) {
        filterTrendWorkoutsByRange(workouts, selectedTimeRange)
    }
    val trendSeries = remember(filteredWorkouts, sportType, selectedMode) {
        WorkoutClusterTrendMath.buildTrendSeries(filteredWorkouts, sportType, selectedMode)
    }
    if (trendSeries.points.size < MIN_TREND_POINTS) return

    var selectedPointId by remember(trendSeries) {
        mutableStateOf<Long?>(trendSeries.points.lastOrNull()?.workoutId)
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val textPaint = rememberAxisTextPaint()

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = CARD_SURFACE_ALPHA),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ClusterTrendControlsRow(
                selectedTimeRange = selectedTimeRange,
                onSelectTimeRange = { selectedTimeRange = it },
                selectedMode = selectedMode,
                onSelectMode = { selectedMode = it },
                isPace = trendSeries.isPace,
                primaryColor = primaryColor
            )
            ClusterTrendCanvasArea(
                trendSeries = trendSeries,
                selectedPointId = selectedPointId,
                onSelectPoint = { workoutId ->
                    selectedPointId = workoutId
                    onSelectWorkout(workoutId)
                },
                primaryColor = primaryColor,
                outlineVariantColor = MaterialTheme.colorScheme.outlineVariant,
                surfaceColor = MaterialTheme.colorScheme.surface,
                avgPrefix = stringResource(R.string.cluster_trend_avg),
                axisTextSizePx = textPaint.textSize,
                textPaint = textPaint
            )
        }
    }
}

private fun filterTrendWorkoutsByRange(
    workouts: List<WorkoutData>,
    timeRange: ClusterTrendTimeRange
): List<WorkoutData> {
    val spanDays = timeRange.spanDays
    if (spanDays == null || workouts.isEmpty()) return workouts
    val latestTimeS = workouts.maxOfOrNull { it.startTimeS } ?: 0L
    val thresholdS = latestTimeS - (spanDays.toLong() * SECONDS_PER_DAY)
    val inRange = workouts.filter { it.startTimeS >= thresholdS }
    val validCount = inRange.count { it.activeTimeSec > 0 && it.avgSpeedMps > 0.0 }
    return if (validCount >= MIN_TREND_POINTS) inRange else workouts
}

@Composable
private fun rememberAxisTextPaint(): Paint {
    val axisTextSizePx = with(LocalDensity.current) { AXIS_TEXT_SIZE_SP.sp.toPx() }
    val onSurfaceVariantArgb = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    return remember(onSurfaceVariantArgb, axisTextSizePx) {
        Paint().apply {
            isAntiAlias = true
            color = onSurfaceVariantArgb
            textSize = axisTextSizePx
            typeface = Typeface.DEFAULT
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClusterTrendControlsRow(
    selectedTimeRange: ClusterTrendTimeRange,
    onSelectTimeRange: (ClusterTrendTimeRange) -> Unit,
    selectedMode: ClusterTrendMetricMode,
    onSelectMode: (ClusterTrendMetricMode) -> Unit,
    isPace: Boolean,
    primaryColor: Color
) {
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = primaryColor.copy(alpha = TTAlpha.Faint),
        selectedLabelColor = primaryColor
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ClusterTrendTimeRange.entries.forEach { range ->
                CompactTrendFilterChip(
                    label = stringResource(range.stringResId),
                    selected = selectedTimeRange == range,
                    chipColors = chipColors,
                    onClick = { onSelectTimeRange(range) }
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isDuration = selectedMode == ClusterTrendMetricMode.DURATION
            CompactTrendFilterChip(
                label = stringResource(R.string.cluster_trend_duration),
                selected = isDuration,
                chipColors = chipColors,
                onClick = { onSelectMode(ClusterTrendMetricMode.DURATION) }
            )
            CompactTrendFilterChip(
                label = stringResource(if (isPace) R.string.cluster_trend_pace else R.string.cluster_trend_speed),
                selected = !isDuration,
                chipColors = chipColors,
                onClick = { onSelectMode(ClusterTrendMetricMode.SPEED_OR_PACE) }
            )
        }
    }
}

@Composable
private fun CompactTrendFilterChip(
    label: String,
    selected: Boolean,
    chipColors: SelectableChipColors,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(text = label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
        },
        modifier = Modifier.height(28.dp),
        colors = chipColors
    )
}

private data class TrendChartStyle(
    val dashEffect: PathEffect,
    val primaryColor: Color,
    val outlineVariantColor: Color,
    val surfaceColor: Color,
    val avgPrefix: String,
    val axisTextSizePx: Float,
    val textPaint: Paint
)

private data class TrendChartDrawContext(
    val trendSeries: ClusterTrendSeries,
    val coords: List<Offset>,
    val selectedPointId: Long?,
    val leftPadding: Float,
    val rightPadding: Float,
    val topPadding: Float,
    val plotHeight: Float,
    val avgCanvasY: Float,
    val dashPath: Path,
    val dashStroke: Stroke,
    val fillPath: Path?,
    val fillBrush: Brush,
    val linePath: Path?,
    val lineStroke: Stroke,
    val outlierStroke: Stroke,
    val primaryColor: Color,
    val outlineVariantColor: Color,
    val surfaceColor: Color,
    val avgPrefix: String,
    val axisTextSizePx: Float,
    val textPaint: Paint
)

@Composable
private fun ClusterTrendCanvasArea(
    trendSeries: ClusterTrendSeries,
    selectedPointId: Long?,
    onSelectPoint: (Long) -> Unit,
    primaryColor: Color,
    outlineVariantColor: Color,
    surfaceColor: Color,
    avgPrefix: String,
    axisTextSizePx: Float,
    textPaint: Paint
) {
    val currentPoints by rememberUpdatedState(trendSeries.points)
    val currentOnSelectPoint by rememberUpdatedState(onSelectPoint)
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(DASH_ON_PX, DASH_OFF_PX), 0f) }

    Box(modifier = Modifier.fillMaxWidth().height(CHART_HEIGHT_DP.dp)) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val leftPadPx = LEFT_GUTTER_DP.dp.toPx()
                        val topPadPx = TOP_PAD_DP.dp.toPx()
                        val rightPadPx = RIGHT_PAD_DP.dp.toPx()
                        val bottomPadPx = BOTTOM_PAD_DP.dp.toPx()
                        val hit = WorkoutClusterTrendMath.findNearestPoint(
                            points = currentPoints,
                            touchX = offset.x - leftPadPx,
                            touchY = offset.y - topPadPx,
                            widthPx = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f),
                            heightPx = (size.height - topPadPx - bottomPadPx).coerceAtLeast(1f),
                            maxDistancePx = TAP_TOLERANCE_DP.dp.toPx()
                        )
                        if (hit != null) currentOnSelectPoint(hit.workoutId)
                    }
                }
                .drawWithCache {
                    val drawCtx = buildTrendDrawContext(
                        trendSeries = trendSeries,
                        selectedPointId = selectedPointId,
                        style = TrendChartStyle(
                            dashEffect = dashEffect,
                            primaryColor = primaryColor,
                            outlineVariantColor = outlineVariantColor,
                            surfaceColor = surfaceColor,
                            avgPrefix = avgPrefix,
                            axisTextSizePx = axisTextSizePx,
                            textPaint = textPaint
                        )
                    )
                    onDrawBehind {
                        drawTrendGridAndSeries(drawCtx)
                        drawTrendAxisLabels(drawCtx)
                        drawTrendPoints(drawCtx)
                        drawTrendAverageBadge(drawCtx)
                    }
                }
        )
    }
}

private fun androidx.compose.ui.draw.CacheDrawScope.buildTrendDrawContext(
    trendSeries: ClusterTrendSeries,
    selectedPointId: Long?,
    style: TrendChartStyle
): TrendChartDrawContext {
    val leftPadding = LEFT_GUTTER_DP.dp.toPx()
    val rightPadding = RIGHT_PAD_DP.dp.toPx()
    val topPadding = TOP_PAD_DP.dp.toPx()
    val bottomPadding = BOTTOM_PAD_DP.dp.toPx()
    val plotWidth = (size.width - leftPadding - rightPadding).coerceAtLeast(1f)
    val plotHeight = (size.height - topPadding - bottomPadding).coerceAtLeast(1f)
    val avgCanvasY = topPadding + (1f - trendSeries.avgNormalizedY) * plotHeight
    val coords = trendSeries.points.map { p ->
        Offset(leftPadding + p.normalizedX * plotWidth, topPadding + (1f - p.normalizedY) * plotHeight)
    }
    val hasSeries = coords.size >= MIN_TREND_POINTS
    val fillPath = if (hasSeries) buildTrendFillPath(coords, topPadding + plotHeight) else null
    val linePath = if (hasSeries) buildTrendLinePath(coords) else null
    val dashPath = Path().apply {
        moveTo(leftPadding, avgCanvasY)
        lineTo(size.width - rightPadding, avgCanvasY)
    }
    return TrendChartDrawContext(
        trendSeries = trendSeries,
        coords = coords,
        selectedPointId = selectedPointId,
        leftPadding = leftPadding,
        rightPadding = rightPadding,
        topPadding = topPadding,
        plotHeight = plotHeight,
        avgCanvasY = avgCanvasY,
        dashPath = dashPath,
        dashStroke = Stroke(width = DASH_STROKE_DP.dp.toPx(), pathEffect = style.dashEffect),
        fillPath = fillPath,
        fillBrush = Brush.verticalGradient(
            colors = listOf(
                style.primaryColor.copy(alpha = FILL_TOP_ALPHA),
                style.primaryColor.copy(alpha = FILL_BOTTOM_ALPHA)
            ),
            startY = topPadding,
            endY = topPadding + plotHeight
        ),
        linePath = linePath,
        lineStroke = Stroke(width = LINE_STROKE_DP.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        outlierStroke = Stroke(width = OUTLIER_STROKE_DP.dp.toPx()),
        primaryColor = style.primaryColor,
        outlineVariantColor = style.outlineVariantColor,
        surfaceColor = style.surfaceColor,
        avgPrefix = style.avgPrefix,
        axisTextSizePx = style.axisTextSizePx,
        textPaint = style.textPaint
    )
}

private fun buildTrendFillPath(coords: List<Offset>, baselineY: Float): Path = Path().apply {
    moveTo(coords.first().x, coords.first().y)
    for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
    lineTo(coords.last().x, baselineY)
    lineTo(coords.first().x, baselineY)
    close()
}

private fun buildTrendLinePath(coords: List<Offset>): Path = Path().apply {
    moveTo(coords.first().x, coords.first().y)
    for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
}

private fun DrawScope.drawTrendGridAndSeries(ctx: TrendChartDrawContext) {
    val gridColor = ctx.outlineVariantColor.copy(alpha = GRIDLINE_ALPHA)
    val gridStrokePx = 1.dp.toPx()
    drawLine(
        gridColor,
        Offset(ctx.leftPadding, ctx.topPadding),
        Offset(size.width - ctx.rightPadding, ctx.topPadding),
        gridStrokePx
    )
    drawLine(
        gridColor,
        Offset(ctx.leftPadding, ctx.topPadding + ctx.plotHeight),
        Offset(size.width - ctx.rightPadding, ctx.topPadding + ctx.plotHeight),
        gridStrokePx
    )
    drawPath(path = ctx.dashPath, color = ctx.outlineVariantColor.copy(alpha = DASH_LINE_ALPHA), style = ctx.dashStroke)
    if (ctx.fillPath != null && ctx.linePath != null) {
        drawPath(path = ctx.fillPath, brush = ctx.fillBrush)
        drawPath(path = ctx.linePath, color = ctx.primaryColor, style = ctx.lineStroke)
    }
}

private fun DrawScope.drawTrendAxisLabels(ctx: TrendChartDrawContext) {
    val series = ctx.trendSeries
    drawContext.canvas.nativeCanvas.apply {
        if (series.yAxisTopLabel.isNotEmpty()) {
            drawText(series.yAxisTopLabel, 2.dp.toPx(), ctx.topPadding + 4.dp.toPx(), ctx.textPaint)
        }
        if (series.yAxisBottomLabel.isNotEmpty()) {
            drawText(series.yAxisBottomLabel, 2.dp.toPx(), ctx.topPadding + ctx.plotHeight, ctx.textPaint)
        }
        if (series.xAxisStartLabel.isNotEmpty()) {
            drawText(series.xAxisStartLabel, ctx.leftPadding, size.height - 4.dp.toPx(), ctx.textPaint)
        }
        if (series.xAxisEndLabel.isNotEmpty()) {
            val endWidth = ctx.textPaint.measureText(series.xAxisEndLabel)
            drawText(
                series.xAxisEndLabel,
                size.width - ctx.rightPadding - endWidth,
                size.height - 4.dp.toPx(),
                ctx.textPaint
            )
        }
    }
}

private fun DrawScope.drawTrendPoints(ctx: TrendChartDrawContext) {
    val points = ctx.trendSeries.points
    val isDense = points.size > DENSE_POINTS_THRESHOLD
    val pointRadius = (if (isDense) DENSE_POINT_RADIUS_DP else REGULAR_POINT_RADIUS_DP).dp.toPx()
    val innerRadius = (if (isDense) DENSE_INNER_RADIUS_DP else REGULAR_INNER_RADIUS_DP).dp.toPx()

    for (i in points.indices) {
        val p = points[i]
        val c = ctx.coords[i]
        when {
            p.workoutId == ctx.selectedPointId -> {
                drawCircle(
                    color = ctx.primaryColor.copy(alpha = SELECTED_HALO_ALPHA),
                    radius = SELECTED_HALO_RADIUS_DP.dp.toPx(),
                    center = c
                )
                drawCircle(color = ctx.primaryColor, radius = SELECTED_OUTER_RADIUS_DP.dp.toPx(), center = c)
                drawCircle(color = ctx.surfaceColor, radius = SELECTED_INNER_RADIUS_DP.dp.toPx(), center = c)
            }
            p.isPr -> {
                drawCircle(color = TTColor.Gold, radius = PR_OUTER_RADIUS_DP.dp.toPx(), center = c)
                drawCircle(color = ctx.surfaceColor, radius = SELECTED_INNER_RADIUS_DP.dp.toPx(), center = c)
            }
            p.isClampedOutlier -> {
                drawCircle(
                    color = ctx.outlineVariantColor,
                    radius = pointRadius + OUTLIER_RING_DELTA_DP.dp.toPx(),
                    center = c,
                    style = ctx.outlierStroke
                )
                drawCircle(color = ctx.primaryColor.copy(alpha = OUTLIER_POINT_ALPHA), radius = pointRadius, center = c)
                drawCircle(color = ctx.surfaceColor, radius = innerRadius, center = c)
            }
            else -> {
                drawCircle(color = ctx.primaryColor, radius = pointRadius, center = c)
                drawCircle(color = ctx.surfaceColor, radius = innerRadius, center = c)
            }
        }
    }
}

private fun DrawScope.drawTrendAverageBadge(ctx: TrendChartDrawContext) {
    if (ctx.trendSeries.formattedAverage.isEmpty()) return
    val avgText = "${ctx.avgPrefix} ${ctx.trendSeries.formattedAverage}"
    val avgWidth = ctx.textPaint.measureText(avgText)
    val avgTextY = if (ctx.avgCanvasY - 4.dp.toPx() < ctx.topPadding + 10.dp.toPx()) {
        ctx.avgCanvasY + 12.dp.toPx()
    } else {
        ctx.avgCanvasY - 4.dp.toPx()
    }
    val badgeLeft = size.width - ctx.rightPadding - avgWidth - 5.dp.toPx()
    val badgeTop = avgTextY - ctx.axisTextSizePx - 1.dp.toPx()
    drawRoundRect(
        color = ctx.surfaceColor.copy(alpha = AVG_BADGE_ALPHA),
        topLeft = Offset(badgeLeft, badgeTop),
        size = Size(avgWidth + 10.dp.toPx(), ctx.axisTextSizePx + 4.dp.toPx()),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
    )
    drawContext.canvas.nativeCanvas.drawText(
        avgText,
        size.width - ctx.rightPadding - avgWidth,
        avgTextY,
        ctx.textPaint
    )
}
