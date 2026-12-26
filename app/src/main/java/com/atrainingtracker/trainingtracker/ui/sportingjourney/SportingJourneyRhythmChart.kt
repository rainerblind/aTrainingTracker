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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.Month
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val RHYTHM_CARD_RADIUS_DP = 12
private const val RHYTHM_READOUT_RADIUS_DP = 8
private const val RHYTHM_SEGMENT_HEIGHT_DP = 34
private const val RHYTHM_CANVAS_HEIGHT_DP = 196
private const val RHYTHM_LEFT_PAD_DP = 56
private const val RHYTHM_RIGHT_PAD_DP = 10
private const val RHYTHM_TOP_PAD_DP = 28
private const val RHYTHM_BOTTOM_PAD_DP = 24
private const val RHYTHM_BAR_TOP_RADIUS_DP = 4
private const val RHYTHM_MAX_BAR_WIDTH_DP = 32
private const val RHYTHM_BAR_FILL_RATIO = 0.68f
private const val RHYTHM_BAR_ALPHA = 0.50f
private const val RHYTHM_DIMMED_BAR_ALPHA = 0.30f
private const val RHYTHM_TRACK_ALPHA = 0.40f
private const val RHYTHM_GRID_ALPHA = 0.45f
private const val RHYTHM_DASH_ON_PX = 6f
private const val RHYTHM_DASH_OFF_PX = 6f
private const val RHYTHM_GUIDE_STROKE_DP = 1
private const val RHYTHM_TOOLTIP_PAD_H_DP = 6
private const val RHYTHM_TOOLTIP_PAD_V_DP = 2
private const val RHYTHM_TOOLTIP_RADIUS_DP = 6
private const val RHYTHM_TOOLTIP_GAP_DP = 4
private const val RHYTHM_METERS_PER_KM = 1000.0
private const val RHYTHM_MAX_YEAR_LABELS = 5
private const val RHYTHM_YEAR_FULL_DISPLAY_THRESHOLD = 6
private const val RHYTHM_Y_LABEL_GAP_DP = 6
private const val RHYTHM_X_LABEL_GAP_DP = 6
private const val RHYTHM_HALF_DIVISOR = 2.0
private const val RHYTHM_HALF_FLOAT = 0.5f
private const val RHYTHM_MAX_NORM_FRAC = 0.9999f
private const val RHYTHM_WHOLE_EPSILON = 1e-6
private const val RHYTHM_MONTHS_COUNT = 12
private const val RHYTHM_WORKOUT_MIN_EVEN = 2
private const val RHYTHM_WORKOUT_SMALL_MAX = 10.0
private const val RHYTHM_WORKOUT_ODD_TWENTY_FIVE = 25
private const val RHYTHM_WORKOUT_PROMOTED_THIRTY = 30.0

private val PREVIEW_MONTHLY_KM = listOf(
    145.0, 180.0, 260.0, 320.0, 410.0, 485.0, 540.0, 460.0, 355.0, 240.0, 165.0, 110.0
)
private val PREVIEW_YEARS = listOf(2019, 2020, 2021, 2022, 2023, 2024, 2025, 2026)
private val PREVIEW_YEARLY_KM = listOf(1420.0, 2180.0, 2650.0, 2340.0, 3120.0, 3680.0, 4210.0, 2890.0)
private const val PREVIEW_MONTHLY_SPEED_KMH = 22.0
private const val PREVIEW_MONTHLY_KM_PER_WORKOUT = 28.0
private const val PREVIEW_YEARLY_SPEED_KMH = 23.0
private const val PREVIEW_YEARLY_KM_PER_WORKOUT = 35.0
private const val PREVIEW_YEAR_2026 = 2026

private data class RhythmPlotBounds(
    val leftPad: Float,
    val rightPad: Float,
    val topPad: Float,
    val plotW: Float,
    val plotH: Float,
    val baselineY: Float
)

private data class RhythmDrawSpec(
    val buckets: List<SportingRhythmBucket>,
    val displayValues: List<Double>,
    val axisMax: Double,
    val metric: SportingRhythmMetric,
    val peakIndex: Int?,
    val selectedIndex: Int?,
    val selectedTooltipLabel: String?,
    val isImperial: Boolean,
    val locale: Locale,
    val palette: TTColor.SportingJourneyPalette,
    val selectedOutlineColor: Color,
    val textMeasurer: TextMeasurer,
    val axisLabelStyle: TextStyle,
    val tooltipTextStyle: TextStyle
)

/**
 * Interactive Training Rhythm & Year-over-Year bar chart with Material 3
 * [SingleChoiceSegmentedButtonRow] metric toggle (`Distance` / `Hours` / `Workouts`),
 * Rule 69 rounded-top / sharp-bottom bars, peak bar accent, and [ChartGestureDisambiguator]
 * tap/scrub inspection that never traps vertical scrolling (`REQ-SPT-008.2`, `ATT-9839`).
 */
@Composable
fun TrainingRhythmChartCard(
    series: SportingRhythmSeries,
    horizon: SportingHorizon,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {
    if (!series.hasContent) return

    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_rhythm_chart_card"),
        shape = RoundedCornerShape(RHYTHM_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        TrainingRhythmCardContent(
            series = series,
            horizon = horizon,
            isImperial = isImperial,
            palette = palette
        )
    }
}

@Composable
private fun TrainingRhythmCardContent(
    series: SportingRhythmSeries,
    horizon: SportingHorizon,
    isImperial: Boolean,
    palette: TTColor.SportingJourneyPalette
) {
    val locale = LocalConfiguration.current.safePrimaryLocale()
    var selectedMetric by remember { mutableStateOf(SportingRhythmMetric.DISTANCE) }
    var selectedIndex by remember(series, selectedMetric) { mutableStateOf<Int?>(null) }

    val peakIndex = remember(series, selectedMetric) {
        findRhythmPeakIndex(series.buckets, selectedMetric)
    }
    val headerTitle = stringResource(
        if (series.isMonthly) {
            R.string.sporting_journey_chart_rhythm_monthly_title
        } else {
            R.string.sporting_journey_chart_rhythm_yearly_title
        }
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        InsightCardHeader(
            icon = Icons.Default.BarChart,
            iconTint = palette.accent,
            title = headerTitle,
            pillLabel = resolveRhythmHeaderPill(series, horizon),
            pillColor = palette.accent
        )
        RhythmMetricSegmentedRow(
            selectedMetric = selectedMetric,
            palette = palette,
            onSelectMetric = { selectedMetric = it }
        )
        RhythmInspectionStrip(
            series = series,
            selectedIndex = selectedIndex,
            peakIndex = peakIndex,
            metric = selectedMetric,
            isImperial = isImperial,
            locale = locale,
            palette = palette
        )
        RhythmBarChartCanvas(
            series = series,
            metric = selectedMetric,
            peakIndex = peakIndex,
            selectedIndex = selectedIndex,
            isImperial = isImperial,
            locale = locale,
            palette = palette,
            onSelectIndex = { selectedIndex = it }
        )
    }
}

@Composable
private fun resolveRhythmHeaderPill(
    series: SportingRhythmSeries,
    horizon: SportingHorizon
): String? = when {
    horizon is SportingHorizon.Year -> horizon.year.toString()
    series.buckets.size >= 2 -> stringResource(
        R.string.sporting_journey_chart_rhythm_span_pill,
        series.buckets.first().key,
        series.buckets.last().key
    )
    series.buckets.size == 1 -> series.buckets.first().key.toString()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RhythmMetricSegmentedRow(
    selectedMetric: SportingRhythmMetric,
    palette: TTColor.SportingJourneyPalette,
    onSelectMetric: (SportingRhythmMetric) -> Unit
) {
    val options = listOf(
        SportingRhythmMetric.DISTANCE to R.string.sporting_journey_rhythm_metric_distance,
        SportingRhythmMetric.HOURS to R.string.sporting_journey_rhythm_metric_hours,
        SportingRhythmMetric.WORKOUTS to R.string.sporting_journey_rhythm_metric_workouts
    )
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(RHYTHM_SEGMENT_HEIGHT_DP.dp)
            .testTag("sporting_journey_rhythm_metric_selector")
    ) {
        options.forEachIndexed { index, (metric, labelRes) ->
            SegmentedButton(
                selected = selectedMetric == metric,
                onClick = { onSelectMetric(metric) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {},
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = palette.accentContainer,
                    activeContentColor = palette.onAccentContainer,
                    activeBorderColor = palette.accent,
                    inactiveContainerColor = palette.statSurface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    inactiveBorderColor = palette.cardBorder
                ),
                modifier = Modifier.testTag("sporting_journey_rhythm_metric_${metric.name.lowercase(Locale.ROOT)}")
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selectedMetric == metric) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RhythmInspectionStrip(
    series: SportingRhythmSeries,
    selectedIndex: Int?,
    peakIndex: Int?,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    val inspected = selectedIndex?.let { series.buckets.getOrNull(it) }
    val peak = peakIndex?.let { series.buckets.getOrNull(it) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(
                if (inspected != null) {
                    "sporting_journey_rhythm_tooltip"
                } else {
                    "sporting_journey_rhythm_readout"
                }
            ),
        shape = RoundedCornerShape(RHYTHM_READOUT_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, if (inspected != null) palette.accent else palette.cardBorder)
    ) {
        if (inspected != null) {
            RhythmSelectedReadoutRow(
                bucket = inspected,
                metric = metric,
                isImperial = isImperial,
                locale = locale,
                palette = palette
            )
        } else {
            RhythmIdleReadoutRow(
                peakBucket = peak,
                metric = metric,
                isImperial = isImperial,
                locale = locale,
                palette = palette
            )
        }
    }
}

@Composable
private fun RhythmSelectedReadoutRow(
    bucket: SportingRhythmBucket,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    val periodLabel = formatBucketFullLabel(bucket, locale)
    val primaryVal = formatRhythmMetricPrimary(bucket, metric, isImperial, locale)
    val hoursText = String.format(locale, "%.1f", bucket.activeHours)
    val secondaryMeta = when (metric) {
        SportingRhythmMetric.DISTANCE -> stringResource(
            R.string.sporting_journey_chart_rhythm_tooltip_meta,
            bucket.workoutCount,
            hoursText
        )
        SportingRhythmMetric.HOURS,
        SportingRhythmMetric.WORKOUTS -> formatJourneyDistance(
            bucket.distanceKm,
            decimals = 0,
            isImperial = isImperial,
            locale = locale
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "$periodLabel · $primaryVal",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = palette.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = secondaryMeta,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RhythmIdleReadoutRow(
    peakBucket: SportingRhythmBucket?,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (peakBucket != null) {
            Text(
                text = stringResource(
                    R.string.sporting_journey_chart_rhythm_peak_summary,
                    formatBucketFullLabel(peakBucket, locale),
                    formatRhythmMetricPrimary(peakBucket, metric, isImperial, locale)
                ),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = stringResource(R.string.sporting_journey_chart_rhythm_tap_hint),
            style = MaterialTheme.typography.labelSmall,
            color = palette.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RhythmBarChartCanvas(
    series: SportingRhythmSeries,
    metric: SportingRhythmMetric,
    peakIndex: Int?,
    selectedIndex: Int?,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onSelectIndex: (Int?) -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val displayValues = remember(series, metric, isImperial) {
        series.buckets.map { toDisplayMetricValue(it, metric, isImperial) }
    }
    val axisMax = remember(displayValues, metric) {
        computeRhythmAxisMax(displayValues.maxOrNull() ?: 0.0, metric)
    }
    val selectedTooltipLabel = selectedIndex
        ?.let { series.buckets.getOrNull(it) }
        ?.let { formatRhythmMetricPrimary(it, metric, isImperial, locale) }

    val drawSpec = RhythmDrawSpec(
        buckets = series.buckets,
        displayValues = displayValues,
        axisMax = axisMax,
        metric = metric,
        peakIndex = peakIndex,
        selectedIndex = selectedIndex,
        selectedTooltipLabel = selectedTooltipLabel,
        isImperial = isImperial,
        locale = locale,
        palette = palette,
        selectedOutlineColor = MaterialTheme.colorScheme.onSurface,
        textMeasurer = textMeasurer,
        axisLabelStyle = MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        tooltipTextStyle = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = "tnum",
            color = palette.onAccentContainer
        )
    )
    val bucketCountState = rememberUpdatedState(series.buckets.size)
    val selectedState = rememberUpdatedState(selectedIndex)
    val onSelectState = rememberUpdatedState(onSelectIndex)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(RHYTHM_CANVAS_HEIGHT_DP.dp)
            .testTag("sporting_journey_rhythm_canvas")
            .rhythmChartGestures(bucketCountState, selectedState, onSelectState)
    ) {
        drawRhythmChart(drawSpec)
    }
}

private fun Modifier.rhythmChartGestures(
    bucketCountState: State<Int>,
    selectedState: State<Int?>,
    onSelectState: State<(Int?) -> Unit>
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val touchSlop = viewConfiguration.touchSlop
        val leftPad = RHYTHM_LEFT_PAD_DP.dp.toPx()
        val rightPad = RHYTHM_RIGHT_PAD_DP.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        var isScrubbing = false
        var isVertical = false
        var lastX = down.position.x
        var lastY = down.position.y

        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                val isTap = !isVertical &&
                    !isScrubbing &&
                    ChartGestureDisambiguator.isSubSlop(lastX - down.position.x, lastY - down.position.y, touchSlop)
                if (isTap) {
                    val idx = resolveBarIndexForX(down.position.x, leftPad, plotW, bucketCountState.value)
                    onSelectState.value(if (idx == selectedState.value) null else idx)
                }
                break
            }
            val pointer = pressed[0]
            lastX = pointer.position.x
            lastY = pointer.position.y
            val dx = lastX - down.position.x
            val dy = lastY - down.position.y
            if (!isScrubbing && !isVertical) {
                isVertical = ChartGestureDisambiguator.isDominantVertical(dx, dy, touchSlop)
                isScrubbing = !isVertical && ChartGestureDisambiguator.isDominantHorizontal(dx, dy, touchSlop)
            }
            if (isScrubbing) {
                pointer.consume()
                onSelectState.value(resolveBarIndexForX(lastX, leftPad, plotW, bucketCountState.value))
            }
        }
    }
}

private fun DrawScope.drawRhythmChart(spec: RhythmDrawSpec) {
    if (spec.buckets.isEmpty()) return
    val leftPad = RHYTHM_LEFT_PAD_DP.dp.toPx()
    val rightPad = RHYTHM_RIGHT_PAD_DP.dp.toPx()
    val topPad = RHYTHM_TOP_PAD_DP.dp.toPx()
    val bottomPad = RHYTHM_BOTTOM_PAD_DP.dp.toPx()
    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
    val bounds = RhythmPlotBounds(
        leftPad = leftPad,
        rightPad = rightPad,
        topPad = topPad,
        plotW = plotW,
        plotH = plotH,
        baselineY = topPad + plotH
    )

    drawRhythmGridAndYAxis(bounds, spec)
    val slotWidth = plotW / spec.buckets.size.toFloat()
    drawRhythmBarsAndXAxis(bounds, slotWidth, spec)

    val selIdx = spec.selectedIndex
    val tooltipLabel = spec.selectedTooltipLabel
    if (selIdx != null && tooltipLabel != null && selIdx in spec.buckets.indices) {
        val centerX = leftPad + slotWidth * (selIdx + RHYTHM_HALF_FLOAT)
        drawSelectedTooltipPill(bounds, centerX, tooltipLabel, spec)
    }
}

private fun DrawScope.drawRhythmBarsAndXAxis(
    bounds: RhythmPlotBounds,
    slotWidth: Float,
    spec: RhythmDrawSpec
) {
    val barWidth = (slotWidth * RHYTHM_BAR_FILL_RATIO).coerceAtMost(RHYTHM_MAX_BAR_WIDTH_DP.dp.toPx())
    val topRadiusPx = RHYTHM_BAR_TOP_RADIUS_DP.dp.toPx()
    val xLabelIndices = resolveVisibleXLabelIndices(spec.buckets)

    spec.buckets.forEachIndexed { idx, bucket ->
        val centerX = bounds.leftPad + slotWidth * (idx + RHYTHM_HALF_FLOAT)
        val barLeft = centerX - barWidth / 2f
        val rawFrac = if (spec.axisMax.isFinite() && spec.axisMax > 0.0 && spec.displayValues[idx].isFinite()) {
            spec.displayValues[idx] / spec.axisMax
        } else {
            0.0
        }
        val valueFrac = if (rawFrac.isFinite()) rawFrac.toFloat().coerceIn(0f, 1f) else 0f
        val barHeight = (bounds.plotH * valueFrac).coerceAtLeast(0f)

        drawRoundedTopBar(
            left = barLeft,
            top = bounds.topPad,
            width = barWidth,
            height = bounds.plotH,
            topRadius = topRadiusPx,
            color = spec.palette.progressTrack.copy(alpha = RHYTHM_TRACK_ALPHA)
        )

        if (barHeight > 0f) {
            val isSelected = idx == spec.selectedIndex
            val barColor = resolveBarFillColor(idx, spec)
            drawRoundedTopBar(
                left = barLeft,
                top = bounds.baselineY - barHeight,
                width = barWidth,
                height = barHeight,
                topRadius = topRadiusPx.coerceAtMost(barHeight),
                color = barColor
            )
            if (isSelected) {
                drawLine(
                    color = spec.selectedOutlineColor.copy(alpha = RHYTHM_GRID_ALPHA),
                    start = Offset(centerX, bounds.topPad),
                    end = Offset(centerX, bounds.baselineY - barHeight),
                    strokeWidth = RHYTHM_GUIDE_STROKE_DP.dp.toPx()
                )
            }
        }

        if (idx in xLabelIndices) {
            val xLabel = formatBucketAxisLabel(bucket, spec.locale)
            val layout = spec.textMeasurer.measure(text = xLabel, style = spec.axisLabelStyle)
            val maxX = (size.width - bounds.rightPad - layout.size.width).coerceAtLeast(bounds.leftPad)
            val clampedX = (centerX - layout.size.width / 2f).coerceIn(bounds.leftPad, maxX)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(clampedX, bounds.baselineY + RHYTHM_X_LABEL_GAP_DP.dp.toPx())
            )
        }
    }
}

private fun resolveBarFillColor(idx: Int, spec: RhythmDrawSpec): Color = when {
    idx == spec.selectedIndex -> spec.palette.accent
    spec.selectedIndex != null -> spec.palette.circadianAccent.copy(alpha = RHYTHM_DIMMED_BAR_ALPHA)
    idx == spec.peakIndex -> spec.palette.accent
    else -> spec.palette.circadianAccent.copy(alpha = RHYTHM_BAR_ALPHA)
}

private fun DrawScope.drawRhythmGridAndYAxis(bounds: RhythmPlotBounds, spec: RhythmDrawSpec) {
    val gridColor = spec.palette.cardBorder.copy(alpha = RHYTHM_GRID_ALPHA)
    val dash = PathEffect.dashPathEffect(floatArrayOf(RHYTHM_DASH_ON_PX, RHYTHM_DASH_OFF_PX), 0f)
    val ticks = listOf(0.0, spec.axisMax / RHYTHM_HALF_DIVISOR, spec.axisMax)
    val yGap = RHYTHM_Y_LABEL_GAP_DP.dp.toPx()

    ticks.forEachIndexed { idx, value ->
        val y = bounds.topPad + bounds.plotH * (1f - idx / 2f)
        drawLine(
            color = gridColor,
            start = Offset(bounds.leftPad, y),
            end = Offset(bounds.leftPad + bounds.plotW, y),
            strokeWidth = 1f,
            pathEffect = if (idx == 0) null else dash
        )
        val tickLabel = formatYAxisTick(
            value = value,
            isTop = idx == 2,
            metric = spec.metric,
            isImperial = spec.isImperial,
            locale = spec.locale
        )
        val layout = spec.textMeasurer.measure(text = tickLabel, style = spec.axisLabelStyle)
        val labelX = (bounds.leftPad - yGap - layout.size.width).coerceAtLeast(0f)
        val maxY = (size.height - layout.size.height).coerceAtLeast(0f)
        val labelY = (y - layout.size.height / 2f).coerceIn(0f, maxY)
        drawText(textLayoutResult = layout, topLeft = Offset(labelX, labelY))
    }
}

private fun DrawScope.drawRoundedTopBar(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    topRadius: Float,
    color: Color
) {
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(left, top, left + width, top + height),
                topLeft = CornerRadius(topRadius, topRadius),
                topRight = CornerRadius(topRadius, topRadius),
                bottomRight = CornerRadius.Zero,
                bottomLeft = CornerRadius.Zero
            )
        )
    }
    drawPath(path = path, color = color)
}

private fun DrawScope.drawSelectedTooltipPill(
    bounds: RhythmPlotBounds,
    centerX: Float,
    text: String,
    spec: RhythmDrawSpec
) {
    val layout = spec.textMeasurer.measure(text = text, style = spec.tooltipTextStyle)
    val padH = RHYTHM_TOOLTIP_PAD_H_DP.dp.toPx()
    val padV = RHYTHM_TOOLTIP_PAD_V_DP.dp.toPx()
    val pillW = layout.size.width + padH * 2f
    val pillH = layout.size.height + padV * 2f
    val rightBound = size.width - bounds.rightPad
    val maxPillX = (rightBound - pillW).coerceAtLeast(bounds.leftPad)
    val pillX = (centerX - pillW / 2f).coerceIn(bounds.leftPad, maxPillX)
    val pillY = (bounds.topPad - pillH - RHYTHM_TOOLTIP_GAP_DP.dp.toPx()).coerceAtLeast(0f)
    val radius = CornerRadius(RHYTHM_TOOLTIP_RADIUS_DP.dp.toPx(), RHYTHM_TOOLTIP_RADIUS_DP.dp.toPx())

    drawRoundRect(
        color = spec.palette.accentContainer,
        topLeft = Offset(pillX, pillY),
        size = Size(pillW, pillH),
        cornerRadius = radius
    )
    drawRoundRect(
        color = spec.palette.accent,
        topLeft = Offset(pillX, pillY),
        size = Size(pillW, pillH),
        cornerRadius = radius,
        style = Stroke(width = 1.dp.toPx())
    )
    drawText(textLayoutResult = layout, topLeft = Offset(pillX + padH, pillY + padV))
}

internal fun computeRhythmAxisMax(rawMax: Double, metric: SportingRhythmMetric): Double = when {
    metric != SportingRhythmMetric.WORKOUTS -> SportingJourneyCalculator.computeNiceAxisMax(rawMax)
    !rawMax.isFinite() || rawMax <= 0.0 -> RHYTHM_WORKOUT_MIN_EVEN.toDouble()
    rawMax <= RHYTHM_WORKOUT_SMALL_MAX -> {
        val ceiled = ceil(rawMax).toInt().coerceAtLeast(RHYTHM_WORKOUT_MIN_EVEN)
        (if (ceiled % 2 == 0) ceiled else ceiled + 1).toDouble()
    }
    else -> {
        val intNice = ceil(SportingJourneyCalculator.computeNiceAxisMax(rawMax))
            .toInt()
            .coerceAtLeast(RHYTHM_WORKOUT_MIN_EVEN)
        when {
            intNice == RHYTHM_WORKOUT_ODD_TWENTY_FIVE -> RHYTHM_WORKOUT_PROMOTED_THIRTY
            intNice % 2 == 0 -> intNice.toDouble()
            else -> (intNice + 1).toDouble()
        }
    }
}

internal fun findRhythmPeakIndex(
    buckets: List<SportingRhythmBucket>,
    metric: SportingRhythmMetric
): Int? {
    var bestIdx: Int? = null
    var bestVal = 0.0
    buckets.forEachIndexed { idx, bucket ->
        val value = bucket.metricValue(metric)
        if (value > bestVal) {
            bestVal = value
            bestIdx = idx
        }
    }
    return bestIdx
}

internal fun resolveBarIndexForX(x: Float, leftPad: Float, plotWidth: Float, count: Int): Int? {
    if (count <= 0 || plotWidth <= 0f) return null
    val norm = ((x - leftPad) / plotWidth).coerceIn(0f, RHYTHM_MAX_NORM_FRAC)
    return (norm * count).toInt().coerceIn(0, count - 1)
}

internal fun resolveVisibleXLabelIndices(buckets: List<SportingRhythmBucket>): Set<Int> {
    if (buckets.isEmpty()) return emptySet()
    val showAll = buckets.first().isMonthly || buckets.size <= RHYTHM_YEAR_FULL_DISPLAY_THRESHOLD
    return if (showAll) {
        buckets.indices.toSet()
    } else {
        val denom = (RHYTHM_MAX_YEAR_LABELS - 1).toDouble()
        val step = ceil((buckets.size - 1).toDouble() / denom).toInt().coerceAtLeast(1)
        val indices = mutableSetOf(0, buckets.lastIndex)
        var i = step
        while (i < buckets.lastIndex) {
            if (buckets.lastIndex - i >= step) {
                indices.add(i)
            }
            i += step
        }
        indices
    }
}

private fun toDisplayMetricValue(
    bucket: SportingRhythmBucket,
    metric: SportingRhythmMetric,
    isImperial: Boolean
): Double = when (metric) {
    SportingRhythmMetric.DISTANCE -> DistanceFormatter.metersToUserUnit(
        meters = bucket.distanceKm * RHYTHM_METERS_PER_KM,
        unit = if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC
    )
    SportingRhythmMetric.HOURS -> bucket.activeHours.takeIf { it.isFinite() } ?: 0.0
    SportingRhythmMetric.WORKOUTS -> bucket.workoutCount.toDouble()
}

internal fun formatYAxisTick(
    value: Double,
    isTop: Boolean,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale
): String {
    val safeValue = if (value.isFinite()) value else 0.0
    val roundedInt = safeValue.roundToInt()
    val isWhole = abs(safeValue - roundedInt.toDouble()) < RHYTHM_WHOLE_EPSILON ||
        metric == SportingRhythmMetric.WORKOUTS
    val num = if (isWhole) {
        String.format(locale, "%.0f", roundedInt.toDouble())
    } else {
        String.format(locale, "%.1f", safeValue)
    }
    if (!isTop) return num
    val unit = when (metric) {
        SportingRhythmMetric.DISTANCE -> DistanceFormatter.shortUnitSuffix(
            if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC
        )
        SportingRhythmMetric.HOURS -> "h"
        SportingRhythmMetric.WORKOUTS -> ""
    }
    return if (unit.isEmpty()) num else "$num$unit"
}

private fun formatBucketAxisLabel(bucket: SportingRhythmBucket, locale: Locale): String =
    if (bucket.isMonthly && bucket.key in 1..RHYTHM_MONTHS_COUNT) {
        Month.of(bucket.key).getDisplayName(JavaTextStyle.NARROW, locale)
    } else {
        bucket.key.toString()
    }

private fun formatBucketFullLabel(bucket: SportingRhythmBucket, locale: Locale): String =
    if (bucket.isMonthly && bucket.key in 1..RHYTHM_MONTHS_COUNT) {
        Month.of(bucket.key).getDisplayName(JavaTextStyle.SHORT, locale)
    } else {
        bucket.key.toString()
    }

@Composable
private fun formatRhythmMetricPrimary(
    bucket: SportingRhythmBucket,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale
): String = when (metric) {
    SportingRhythmMetric.DISTANCE -> formatJourneyDistance(
        distanceKm = bucket.distanceKm,
        decimals = 0,
        isImperial = isImperial,
        locale = locale
    )
    SportingRhythmMetric.HOURS -> stringResource(
        R.string.sporting_journey_chart_rhythm_hours_val,
        String.format(locale, "%.1f", bucket.activeHours)
    )
    SportingRhythmMetric.WORKOUTS -> stringResource(
        R.string.sporting_journey_chart_rhythm_workouts_val,
        bucket.workoutCount
    )
}

internal fun previewMonthlyRhythmSeries(): SportingRhythmSeries = SportingRhythmSeries(
    isMonthly = true,
    buckets = PREVIEW_MONTHLY_KM.mapIndexed { idx, d ->
        SportingRhythmBucket(
            key = idx + 1,
            isMonthly = true,
            distanceKm = d,
            activeHours = d / PREVIEW_MONTHLY_SPEED_KMH,
            workoutCount = (d / PREVIEW_MONTHLY_KM_PER_WORKOUT).roundToInt().coerceAtLeast(1)
        )
    }
)

internal fun previewYearlyRhythmSeries(): SportingRhythmSeries = SportingRhythmSeries(
    isMonthly = false,
    buckets = PREVIEW_YEARS.zip(PREVIEW_YEARLY_KM).map { (yr, d) ->
        SportingRhythmBucket(
            key = yr,
            isMonthly = false,
            distanceKm = d,
            activeHours = d / PREVIEW_YEARLY_SPEED_KMH,
            workoutCount = (d / PREVIEW_YEARLY_KM_PER_WORKOUT).roundToInt()
        )
    }
)

@Preview(showBackground = true, name = "Rhythm Chart - Monthly Light")
@Composable
private fun RhythmMonthlyLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        TrainingRhythmChartCard(
            series = previewMonthlyRhythmSeries(),
            horizon = SportingHorizon.Year(PREVIEW_YEAR_2026),
            isImperial = false,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Rhythm Chart - Yearly Dark")
@Composable
private fun RhythmYearlyDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        TrainingRhythmChartCard(
            series = previewYearlyRhythmSeries(),
            horizon = SportingHorizon.AllTime,
            isImperial = false,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Rhythm Chart - AMOLED Imperial")
@Composable
private fun RhythmAmoledImperialPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        TrainingRhythmChartCard(
            series = previewYearlyRhythmSeries(),
            horizon = SportingHorizon.AllTime,
            isImperial = true,
            modifier = Modifier.padding(16.dp)
        )
    }
}
