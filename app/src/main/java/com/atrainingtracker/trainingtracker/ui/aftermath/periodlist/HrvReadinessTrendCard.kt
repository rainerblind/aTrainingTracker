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
import android.graphics.Paint
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.ui.hrv.HrvContextTagFormatter
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/**
 * Longitudinal Heart Rate Variability (HRV) readiness trend card in Periods screen
 * (`REQ-PER-033`, `TST-PER-041`).
 *
 * Visualizes daily resting `ln(rMSSD)` or `rMSSD ms` scatter readings, the 7-day rolling average,
 * and the 60-day Smallest Worthwhile Change (SWC) normal corridor for the selected posture,
 * with optional synchronized daily training-load context and gesture-safe scrubbing.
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
    modifier: Modifier = Modifier
) {
    if (series == null || (series.points.isEmpty() && series.availablePostures.isEmpty())) {
        return
    }

    var activeModality by remember(series.posture, series.availableModalities, series.sensorModality) {
        mutableStateOf(series.sensorModality)
    }
    val displayedSeries = series.seriesByModality[activeModality] ?: series

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // Header: Title & Subtitle
            Text(
                text = stringResource(R.string.hrv_readiness_trend_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.hrv_readiness_trend_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            // Posture Selection Chips
            val available = if (series.availablePostures.isNotEmpty()) {
                series.availablePostures
            } else {
                listOf(HrvPosture.SUPINE, HrvPosture.SEATED, HrvPosture.STANDING)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                available.forEach { posture ->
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
                        label = { Text(postureLabel, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            // Sensor Modality Cohort Selector (REQ-HRV-049.4 / design_guidelines.md §1)
            if (series.availableModalities.size > 1 && selectedPosture != HrvPosture.OVERNIGHT_WEARABLE) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp)
                        .height(28.dp)
                        .testTag("hrv_trend_modality_selector")
                ) {
                    series.availableModalities.forEachIndexed { index, modality ->
                        val isSelected = activeModality == modality
                        val label = when (modality) {
                            HrvSensorModality.ECG -> stringResource(R.string.hrv_modality_ecg_short)
                            HrvSensorModality.OPTICAL_PPI -> stringResource(R.string.hrv_modality_optical_ppi_short)
                        }
                        SegmentedButton(
                            selected = isSelected,
                            onClick = { activeModality = modality },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = series.availableModalities.size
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

            // Provenance Badge for Overnight Wearable (REQ-PER-033.1) or Optical PPI (REQ-HRV-049.4)
            if (selectedPosture == HrvPosture.OVERNIGHT_WEARABLE) {
                val latestNote = displayedSeries.points.lastOrNull { it.notes != null }?.notes
                val badgeText = parseProvenanceBadge(latestNote)
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            } else if (displayedSeries.sensorModality == HrvSensorModality.OPTICAL_PPI) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .padding(top = 4.dp, bottom = 2.dp)
                        .testTag("hrv_trend_optical_badge")
                ) {
                    Text(
                        text = stringResource(R.string.hrv_modality_optical_ppi_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Controls Row: Metric mode & Training Load toggle
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                // Metric Selector (ln(rMSSD) vs rMSSD)
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.height(28.dp)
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

                // Training Load Toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.hrv_readiness_toggle_training_load),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Switch(
                        checked = showTrainingLoad,
                        onCheckedChange = onToggleTrainingLoad,
                        modifier = Modifier.height(32.dp)
                    )
                }
            }

            // Chart Canvas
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
                        .height(180.dp),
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .padding(top = 8.dp)
                )
            }

            // Legend Row (FlowRow prevents mid-word wrapping across stress locales like de/pl)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // SWC Corridor Pill
                Surface(
                    color = TTColor.ReadinessOptimal.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(4.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, TTColor.ReadinessOptimal.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = stringResource(R.string.hrv_readiness_swc_baseline_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                // Rolling 7d Line Pill
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.hrv_readiness_rolling_avg_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                if (showTrainingLoad && displayedSeries.maxTrainingLoad > 0.0) {
                    Surface(
                        color = TTColor.PmcAtlMagenta.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.testTag("hrv_trend_training_load_legend")
                    ) {
                        Text(
                            text = stringResource(R.string.hrv_readiness_toggle_training_load),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

private const val CANVAS_LEFT_PAD_DP = 48
private const val CANVAS_RIGHT_PAD_DP = 16
private const val CANVAS_TOP_PAD_DP = 16
private const val CANVAS_BOTTOM_PAD_DP = 26
private const val LOAD_BAR_MIN_WIDTH_DP = 3
private const val LOAD_BAR_MAX_WIDTH_DP = 14
private const val LOAD_BAR_MIN_HEIGHT_DP = 2
private const val LOAD_BAR_CORNER_RADIUS_DP = 2
private const val LOAD_BAR_MAX_HEIGHT_FRACTION = 0.45f
private const val LOAD_BAR_ALPHA = 0.30f
private const val LOAD_BAR_ACTIVE_ALPHA = 0.65f
private const val LOAD_BAR_ACTIVE_STROKE_ALPHA = 0.90f
private const val LOAD_BAR_ACTIVE_STROKE_DP = 1.2f
private const val X_AXIS_TICK_LENGTH_DP = 4
private const val X_AXIS_TICK_STROKE_DP = 1
private const val X_AXIS_LABEL_BASELINE_OFFSET_DP = 18
private const val X_AXIS_LABEL_MIN_GAP_DP = 4
private const val X_AXIS_LABEL_EDGE_PAD_DP = 4
private const val X_AXIS_LABEL_LEFT_OVERHANG_DP = 8
private const val X_AXIS_TARGET_TICK_COUNT = 4
private const val X_AXIS_CENTER_FACTOR = 0.5f
private const val ISO_DATE_MIN_LENGTH = 10
private const val ISO_MONTH_DAY_START_INDEX = 5

/**
 * Pure Canvas renderer for the longitudinal HRV readiness trend (`REQ-PER-033`, `TST-PER-041`).
 *
 * Implements touch scrubbing with slope disambiguation (`ChartGestureDisambiguator`),
 * Rule 48 outlier-resilient Y-clamping, explicit X/Y scale labels, and Rule 69 bottom-anchored
 * rounded load bars centered at half-day offset `D + 0.5` between consecutive morning HRV points.
 */
@Composable
fun HrvReadinessTrendCanvas(
    series: HrvTrendSeries,
    showTrainingLoad: Boolean,
    modifier: Modifier = Modifier
) {
    val points = series.points
    val context = LocalContext.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    var scrubbedPoint by remember(series.posture, series.sensorModality, series.metricMode) {
        mutableStateOf<HrvTrendPoint?>(null)
    }

    val currentPointsState by rememberUpdatedState(points)
    val currentShowTrainingLoad by rememberUpdatedState(showTrainingLoad)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val swcCorridorColor = TTColor.ReadinessOptimal.copy(alpha = 0.15f)
    val swcBoundaryColor = TTColor.ReadinessOptimal.copy(alpha = 0.60f)
    val trainingLoadBarColor = TTColor.PmcAtlMagenta.copy(alpha = LOAD_BAR_ALPHA)
    val trainingLoadActiveBarColor = TTColor.PmcAtlMagenta.copy(alpha = LOAD_BAR_ACTIVE_ALPHA)
    val trainingLoadActiveStrokeColor = TTColor.PmcAtlMagenta.copy(alpha = LOAD_BAR_ACTIVE_STROKE_ALPHA)
    val cursorColor = MaterialTheme.colorScheme.onSurface
    val tooltipBgColor = MaterialTheme.colorScheme.inverseSurface
    val tooltipTextColor = MaterialTheme.colorScheme.inverseOnSurface

    Canvas(
        modifier = modifier
            .testTag("hrv_readiness_trend_canvas")
            .pointerInput(series.posture, series.sensorModality, series.metricMode) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var isDragging = false
                    var isVerticalScrolling = false

                    val leftPad = CANVAS_LEFT_PAD_DP.dp.toPx()
                    val rightPad = CANVAS_RIGHT_PAD_DP.dp.toPx()
                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val minBarW = LOAD_BAR_MIN_WIDTH_DP.dp.toPx()
                    val maxBarW = LOAD_BAR_MAX_WIDTH_DP.dp.toPx()

                    val downGeometry = HrvReadinessTrendMath.computeXAxisGeometry(
                        points = currentPointsState,
                        plotLeft = leftPad,
                        plotWidth = plotW,
                        showTrainingLoad = currentShowTrainingLoad,
                        minBarWidthPx = minBarW,
                        maxBarWidthPx = maxBarW
                    )
                    val initialPoint = HrvReadinessTrendMath.findNearestPoint(
                        touchX = down.position.x,
                        geometry = downGeometry,
                        points = currentPointsState
                    )
                    if (initialPoint != null) {
                        scrubbedPoint = initialPoint
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            scrubbedPoint = null
                            break
                        }

                        if (pressed.size == 1) {
                            val pointer = pressed[0]
                            val diffX = pointer.position.x - down.position.x
                            val diffY = pointer.position.y - down.position.y

                            if (!isDragging && !isVerticalScrolling) {
                                if (ChartGestureDisambiguator.isDominantVertical(diffX, diffY, touchSlop)) {
                                    isVerticalScrolling = true
                                    scrubbedPoint = null
                                } else if (ChartGestureDisambiguator.isDominantHorizontal(diffX, diffY, touchSlop)) {
                                    isDragging = true
                                }
                            }

                            if (isDragging) {
                                pointer.consume()
                                val moveGeometry = HrvReadinessTrendMath.computeXAxisGeometry(
                                    points = currentPointsState,
                                    plotLeft = leftPad,
                                    plotWidth = plotW,
                                    showTrainingLoad = currentShowTrainingLoad,
                                    minBarWidthPx = minBarW,
                                    maxBarWidthPx = maxBarW
                                )
                                scrubbedPoint = HrvReadinessTrendMath.findNearestPoint(
                                    touchX = pointer.position.x,
                                    geometry = moveGeometry,
                                    points = currentPointsState
                                )
                            }
                        }
                    }
                }
            }
    ) {
        val leftPad = CANVAS_LEFT_PAD_DP.dp.toPx()
        val rightPad = CANVAS_RIGHT_PAD_DP.dp.toPx()
        val topPad = CANVAS_TOP_PAD_DP.dp.toPx()
        val bottomPad = CANVAS_BOTTOM_PAD_DP.dp.toPx()

        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val yMin = series.yMin
        val yMax = series.yMax
        val ySpan = (yMax - yMin).coerceAtLeast(0.01)

        val geometry = HrvReadinessTrendMath.computeXAxisGeometry(
            points = points,
            plotLeft = leftPad,
            plotWidth = plotW,
            showTrainingLoad = showTrainingLoad,
            minBarWidthPx = LOAD_BAR_MIN_WIDTH_DP.dp.toPx(),
            maxBarWidthPx = LOAD_BAR_MAX_WIDTH_DP.dp.toPx()
        )

        fun valueToY(v: Double): Float {
            val norm = ((v - yMin) / ySpan).coerceIn(0.0, 1.0).toFloat()
            return topPad + plotH * (1f - norm)
        }

        // 1. Horizontal Grid Lines & Y-Axis Scale Labels (Rule 48)
        val textPaint = Paint().apply {
            isAntiAlias = true
            color = labelColor.toArgb()
            textSize = 10.sp.toPx()
        }

        val gridSteps = 3
        val locale = Locale.getDefault()
        for (i in 0..gridSteps) {
            val frac = i.toFloat() / gridSteps.toFloat()
            val y = topPad + plotH * (1f - frac)
            val v = yMin + ySpan * frac

            drawLine(
                color = gridColor,
                start = Offset(leftPad, y),
                end = Offset(leftPad + plotW, y),
                strokeWidth = 1.dp.toPx()
            )

            val label = if (series.metricMode == HrvTrendMetricMode.LN_RMSSD) {
                String.format(locale, "%.1f", v)
            } else {
                String.format(locale, "%.0f", v)
            }
            drawContext.canvas.nativeCanvas.drawText(label, 4.dp.toPx(), y + 4.dp.toPx(), textPaint)
        }

        // 2. Optional Training Load Bars in Background centered at D + 0.5 (Rule 69 rounded top, sharp bottom)
        val activeScrub = scrubbedPoint
        if (showTrainingLoad && series.maxTrainingLoad > 0.0) {
            drawTrainingLoadBars(
                points = points,
                maxLoad = series.maxTrainingLoad,
                geometry = geometry,
                topPad = topPad,
                plotH = plotH,
                activeEpochDay = activeScrub?.epochDay,
                palette = TrainingLoadBarPalette(
                    barColor = trainingLoadBarColor,
                    activeBarColor = trainingLoadActiveBarColor,
                    activeStrokeColor = trainingLoadActiveStrokeColor
                )
            )
        }

        // 3. Shaded 60-Day SWC Corridor
        val corridorPoints = points.mapNotNull { p ->
            if (p.swcLower != null && p.swcUpper != null) {
                Triple(geometry.hrvPointX(p.epochDay), valueToY(p.swcLower), valueToY(p.swcUpper))
            } else {
                null
            }
        }

        if (corridorPoints.size >= 2) {
            val corridorPath = Path().apply {
                moveTo(corridorPoints.first().first, corridorPoints.first().third)
                for (pt in corridorPoints) {
                    lineTo(pt.first, pt.third) // upper boundary
                }
                for (k in corridorPoints.indices.reversed()) {
                    val pt = corridorPoints[k]
                    lineTo(pt.first, pt.second) // lower boundary
                }
                close()
            }
            drawPath(corridorPath, color = swcCorridorColor)

            // Dashed Upper and Lower SWC lines
            val upperPath = Path().apply {
                moveTo(corridorPoints.first().first, corridorPoints.first().third)
                for (pt in corridorPoints) lineTo(pt.first, pt.third)
            }
            val lowerPath = Path().apply {
                moveTo(corridorPoints.first().first, corridorPoints.first().second)
                for (pt in corridorPoints) lineTo(pt.first, pt.second)
            }
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            drawPath(
                upperPath,
                color = swcBoundaryColor,
                style = Stroke(width = 1.2.dp.toPx(), pathEffect = dashEffect)
            )
            drawPath(
                lowerPath,
                color = swcBoundaryColor,
                style = Stroke(width = 1.2.dp.toPx(), pathEffect = dashEffect)
            )
        }

        // 4. Status-Colored 7-Day Rolling Average Line
        val rollingPoints = points.mapNotNull { p ->
            p.mu7d?.let { Pair(p, Offset(geometry.hrvPointX(p.epochDay), valueToY(it))) }
        }

        if (rollingPoints.size >= 2) {
            for (k in 0 until rollingPoints.size - 1) {
                val (p1, offset1) = rollingPoints[k]
                val (p2, offset2) = rollingPoints[k + 1]
                val segmentColor = when (p2.status) {
                    ReadinessStatus.OPTIMAL -> TTColor.ReadinessOptimal
                    ReadinessStatus.FATIGUED_LOW -> TTColor.ReadinessFatigued
                    ReadinessStatus.ABOVE_NORMAL -> TTColor.ReadinessElevated
                    ReadinessStatus.CALIBRATING -> TTColor.ReadinessCalibrating
                }
                drawLine(
                    color = segmentColor,
                    start = offset1,
                    end = offset2,
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // 5. Daily Scatter Points (Color-coded by ReadinessStatus)
        points.forEach { p ->
            val raw = p.rawValue ?: return@forEach
            val ptX = geometry.hrvPointX(p.epochDay)
            val ptY = valueToY(raw)
            val ptColor = when (p.status) {
                ReadinessStatus.OPTIMAL -> TTColor.ReadinessOptimal
                ReadinessStatus.FATIGUED_LOW -> TTColor.ReadinessFatigued
                ReadinessStatus.ABOVE_NORMAL -> TTColor.ReadinessElevated
                ReadinessStatus.CALIBRATING -> TTColor.ReadinessCalibrating
            }

            // Outer halo
            drawCircle(
                color = ptColor.copy(alpha = 0.35f),
                radius = 5.dp.toPx(),
                center = Offset(ptX, ptY)
            )
            // Solid center
            drawCircle(
                color = ptColor,
                radius = 3.dp.toPx(),
                center = Offset(ptX, ptY)
            )
        }

        // 6. X-Axis Date Markers aligned to morning HRV day ticks (Rule 48)
        drawXAxisDateTicks(
            points = points,
            geometry = geometry,
            leftPad = leftPad,
            axisBottomY = topPad + plotH,
            tickColor = gridColor,
            textPaint = textPaint,
            locale = locale
        )

        // 7. Touch Scrubbing Tooltip & Vertical Cursor
        if (activeScrub != null) {
            val cursorX = HrvReadinessTrendMath.scrubCursorX(activeScrub, geometry)

            drawLine(
                color = cursorColor.copy(alpha = 0.70f),
                start = Offset(cursorX, topPad),
                end = Offset(cursorX, topPad + plotH),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
            )

            val tooltipLines = formatHrvTrendTooltipLines(
                point = activeScrub,
                metricMode = series.metricMode,
                locale = locale,
                context = context,
                showTrainingLoad = showTrainingLoad
            )

            val tooltipPaint = Paint().apply {
                isAntiAlias = true
                color = tooltipTextColor.toArgb()
                textSize = 10.sp.toPx()
                isFakeBoldText = true
            }

            val bgPaint = Paint().apply {
                isAntiAlias = true
                color = tooltipBgColor.toArgb()
            }

            val maxLineW = tooltipLines.maxOf { tooltipPaint.measureText(it) }
            val lineHeightPx = 13.sp.toPx()
            val padH = 6.dp.toPx()
            val preferredMinTipX = leftPad + padH
            val preferredMaxTipX = (size.width - maxLineW - padH).coerceAtLeast(padH)
            val tipX = if (preferredMinTipX <= preferredMaxTipX) {
                (cursorX - maxLineW * 0.5f).coerceIn(preferredMinTipX, preferredMaxTipX)
            } else {
                preferredMaxTipX
            }
            val firstBaselineY = topPad + 4.dp.toPx()
            val bottomY = firstBaselineY + (tooltipLines.size - 1) * lineHeightPx + 4.dp.toPx()

            drawContext.canvas.nativeCanvas.drawRoundRect(
                tipX - padH,
                firstBaselineY - 12.dp.toPx(),
                tipX + maxLineW + padH,
                bottomY,
                4.dp.toPx(),
                4.dp.toPx(),
                bgPaint
            )

            tooltipLines.forEachIndexed { idx, line ->
                drawContext.canvas.nativeCanvas.drawText(
                    line,
                    tipX,
                    firstBaselineY + idx * lineHeightPx,
                    tooltipPaint
                )
            }
        }
    }
}

private data class TrainingLoadBarPalette(
    val barColor: Color,
    val activeBarColor: Color,
    val activeStrokeColor: Color
)

private fun DrawScope.drawTrainingLoadBars(
    points: List<HrvTrendPoint>,
    maxLoad: Double,
    geometry: HrvTrendXAxisGeometry,
    topPad: Float,
    plotH: Float,
    activeEpochDay: Long?,
    palette: TrainingLoadBarPalette
) {
    val cornerRadius = CornerRadius(LOAD_BAR_CORNER_RADIUS_DP.dp.toPx(), LOAD_BAR_CORNER_RADIUS_DP.dp.toPx())
    val minBarHeightPx = LOAD_BAR_MIN_HEIGHT_DP.dp.toPx()
    val axisBottomY = topPad + plotH
    val activeStrokePx = LOAD_BAR_ACTIVE_STROKE_DP.dp.toPx()

    points.forEach { p ->
        val load = p.trainingLoad
        if (load != null && load > 0.0) {
            val barH = (load / maxLoad * (plotH * LOAD_BAR_MAX_HEIGHT_FRACTION))
                .toFloat()
                .coerceAtLeast(minBarHeightPx)
            val barLeft = geometry.trainingLoadBarLeftX(p.epochDay)
            val barRight = geometry.trainingLoadBarRightX(p.epochDay)
            val barY = axisBottomY - barH
            val isHighlighted = activeEpochDay != null && p.epochDay == activeEpochDay

            val barPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = Rect(barLeft, barY, barRight, axisBottomY),
                        topLeft = cornerRadius,
                        topRight = cornerRadius,
                        bottomLeft = CornerRadius.Zero,
                        bottomRight = CornerRadius.Zero
                    )
                )
            }
            drawPath(barPath, color = if (isHighlighted) palette.activeBarColor else palette.barColor)
            if (isHighlighted) {
                drawPath(barPath, color = palette.activeStrokeColor, style = Stroke(width = activeStrokePx))
            }
        }
    }
}

private fun DrawScope.drawXAxisDateTicks(
    points: List<HrvTrendPoint>,
    geometry: HrvTrendXAxisGeometry,
    leftPad: Float,
    axisBottomY: Float,
    tickColor: Color,
    textPaint: Paint,
    locale: Locale
) {
    val dateStep = max(1, points.size / X_AXIS_TARGET_TICK_COUNT)
    val dateFormatter = DateTimeFormatter.ofPattern("d MMM", locale)
    val tickLenPx = X_AXIS_TICK_LENGTH_DP.dp.toPx()
    val tickStrokePx = X_AXIS_TICK_STROKE_DP.dp.toPx()
    val labelBaselineY = axisBottomY + X_AXIS_LABEL_BASELINE_OFFSET_DP.dp.toPx()
    val minGapPx = X_AXIS_LABEL_MIN_GAP_DP.dp.toPx()
    val minLabelLeft = (leftPad - X_AXIS_LABEL_LEFT_OVERHANG_DP.dp.toPx()).coerceAtLeast(0f)
    val rightEdgePadPx = X_AXIS_LABEL_EDGE_PAD_DP.dp.toPx()
    var lastLabelRight = Float.NEGATIVE_INFINITY

    for (i in points.indices step dateStep) {
        val p = points[i]
        val tickX = geometry.hrvPointX(p.epochDay)
        val shortDate = try {
            LocalDate.parse(p.dateIso).format(dateFormatter)
        } catch (_: Exception) {
            if (p.dateIso.length >= ISO_DATE_MIN_LENGTH) {
                p.dateIso.substring(ISO_MONTH_DAY_START_INDEX)
            } else {
                p.dateIso
            }
        }
        val textWidth = textPaint.measureText(shortDate)
        val maxLabelLeft = (size.width - textWidth - rightEdgePadPx).coerceAtLeast(minLabelLeft)
        val labelLeft = (tickX - textWidth * X_AXIS_CENTER_FACTOR).coerceIn(minLabelLeft, maxLabelLeft)
        if (labelLeft < lastLabelRight + minGapPx) {
            continue
        }

        drawLine(
            color = tickColor,
            start = Offset(tickX, axisBottomY),
            end = Offset(tickX, axisBottomY + tickLenPx),
            strokeWidth = tickStrokePx
        )
        drawContext.canvas.nativeCanvas.drawText(shortDate, labelLeft, labelBaselineY, textPaint)
        lastLabelRight = labelLeft + textWidth
    }
}

@Preview(name = "HRV Readiness Trend - Light Mode", showBackground = true)
@Composable
private fun HrvReadinessTrendCardLightPreview() {
    ATrainingTrackerTheme {
        val samplePoints = listOf(
            HrvTrendPoint("2026-11-01", 1730419200000L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0),
            HrvTrendPoint("2026-11-02", 1730505600000L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0),
            HrvTrendPoint("2026-11-03", 1730592000000L, 3.78, 4.02, 3.85, 4.25, ReadinessStatus.FATIGUED_LOW, 110.0),
            HrvTrendPoint("2026-11-04", 1730678400000L, 4.15, 4.06, 3.85, 4.25, ReadinessStatus.OPTIMAL, 25.0),
            HrvTrendPoint("2026-11-05", 1730764800000L, 4.35, 4.12, 3.85, 4.25, ReadinessStatus.ABOVE_NORMAL, 50.0)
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
            onToggleTrainingLoad = {}
        )
    }
}

@Preview(name = "HRV Readiness Trend - Dark Mode", showBackground = true)
@Composable
private fun HrvReadinessTrendCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        val samplePoints = listOf(
            HrvTrendPoint("2026-11-01", 1730419200000L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0),
            HrvTrendPoint("2026-11-02", 1730505600000L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0)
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
            onToggleTrainingLoad = {}
        )
    }
}

/**
 * Formats scrubbing tooltip lines for [HrvReadinessTrendCanvas], explicitly associating Day `D`'s
 * localized training load with Day `D` when [showTrainingLoad] is active and appending localized
 * context tags (including alcohol portion counts when recorded) (`REQ-PER-033`, `REQ-HRV-054`).
 */
@VisibleForTesting
internal fun formatHrvTrendTooltipLines(
    point: HrvTrendPoint,
    metricMode: HrvTrendMetricMode,
    locale: Locale,
    context: Context,
    showTrainingLoad: Boolean = false
): List<String> {
    val formattedDate = try {
        LocalDate.parse(point.dateIso).format(DateTimeFormatter.ofPattern("d MMM", locale))
    } catch (_: Exception) {
        point.dateIso
    }
    val hasPositiveLoad = point.trainingLoad != null && point.trainingLoad > 0.0

    val lines = mutableListOf<String>()
    if (point.rawValue != null) {
        val valStr = if (metricMode == HrvTrendMetricMode.LN_RMSSD) {
            String.format(locale, "%.2f", point.rawValue)
        } else {
            String.format(locale, "%.1f ms", point.rawValue)
        }
        val swcStr = if (point.swcLower != null && point.swcUpper != null) {
            String.format(locale, " [SWC: %.2f – %.2f]", point.swcLower, point.swcUpper)
        } else {
            ""
        }
        lines.add("$formattedDate: $valStr$swcStr")
        if (showTrainingLoad && hasPositiveLoad) {
            val loadLabel = context.getString(R.string.hrv_readiness_toggle_training_load)
            lines.add(String.format(locale, "%s (%s): %.0f", loadLabel, formattedDate, point.trainingLoad))
        }
    } else if (hasPositiveLoad) {
        val loadLabel = context.getString(R.string.hrv_readiness_toggle_training_load)
        lines.add(String.format(locale, "%s: %s %.0f", formattedDate, loadLabel, point.trainingLoad))
    } else {
        lines.add(formattedDate)
    }

    val tagsSummary = HrvContextTagFormatter.formatSummary(point.contextTags, context)
    if (tagsSummary != null) {
        lines.add(tagsSummary)
    }
    return lines
}

/**
 * Parses source provenance badge text from notes string (`REQ-PER-033.1`).
 */
@VisibleForTesting
internal fun parseProvenanceBadge(notes: String?): String {
    if (notes == null || !notes.startsWith("HealthConnect", ignoreCase = true)) return "Health Connect"
    val parts = notes.split(":")
    if (parts.size >= 2) {
        val pkg = parts[1].lowercase()
        val appName = when {
            pkg.contains("oura") -> "Oura"
            pkg.contains("fitbit") -> "Fitbit"
            pkg.contains("whoop") -> "Whoop"
            pkg.contains("garmin") -> "Garmin"
            pkg.contains("shealth") || pkg.contains("samsung") -> "Samsung Health"
            pkg.contains("fitness") || pkg.contains("google") -> "Google Fit"
            pkg.contains("withings") -> "Withings"
            pkg.contains("polar") -> "Polar"
            pkg.contains("coros") -> "Coros"
            else -> {
                val lastPart = pkg.substringAfterLast('.')
                if (lastPart.isNotBlank()) lastPart.replaceFirstChar { it.uppercase() } else ""
            }
        }
        return if (appName.isNotBlank()) "Health Connect ($appName)" else "Health Connect"
    }
    return "Health Connect"
}
