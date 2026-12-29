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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.content.res.Configuration
import android.graphics.Paint
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlin.math.roundToInt

/**
 * Benchmark interval definitions for Mean Maximal Power (MMP) analysis.
 *
 * @property durationSeconds Interval duration in seconds.
 * @property label Short label for axis and callout badges.
 */
enum class MmpBenchmark(val durationSeconds: Int, val label: String) {
    SPRINT_5S(5, "5s"),
    ANAEROBIC_1M(60, "1m"),
    VO2MAX_5M(300, "5m"),
    FTP_20M(1200, "20m");

    companion object {
        val ALL = entries
        const val MIN_DURATION_SEC = MmpCurveChartMath.DEFAULT_LIVE_MIN_DURATION_SEC
        const val MAX_DURATION_SEC = MmpCurveChartMath.DEFAULT_LIVE_MAX_DURATION_SEC

        /**
         * Maps duration in seconds to a normalized logarithmic fraction `[0.0..1.0]`.
         * Delegates to shared [MmpCurveChartMath.durationToLogFraction].
         */
        fun durationToLogFraction(
            seconds: Int,
            minSec: Int = MIN_DURATION_SEC,
            maxSec: Int = MAX_DURATION_SEC
        ): Float = MmpCurveChartMath.durationToLogFraction(seconds, minSec, maxSec)
    }
}

/**
 * Detail of a personal record breakthrough for an MMP duration benchmark (REQ-TRK-058.6).
 */
data class MmpBreakthroughInfo(
    val benchmark: MmpBenchmark,
    val sessionWatts: Double,
    val referenceWatts: Double,
    val deltaWatts: Double
)

/**
 * Telemetry model holding real-time Mean Maximal Power (MMP) data for chart presentation.
 *
 * @property rollingMeans Map of benchmark duration in seconds to current rolling average power in Watts.
 * @property peakPowers Map of benchmark duration in seconds to session peak sustained power in Watts.
 * @property instantaneousPower Current 1-second cycling power in Watts.
 * @property referencePoints Historical personal record benchmarks in Watts (e.g. 5s -> 650W, 60s -> 420W).
 */
@Immutable
data class LiveMmpCurveData(
    val rollingMeans: Map<Int, Double> = emptyMap(),
    val peakPowers: Map<Int, Double> = emptyMap(),
    val instantaneousPower: Double? = null,
    val referencePoints: Map<Int, Double> = emptyMap(),
    val referenceWindow: MmpPrReferenceWindow = MmpPrReferenceWindow.ALL_TIME
) {
    /**
     * Returns benchmark intervals where session peak power exceeds the historical reference PR
     * while staying within duration-dependent physiological PR ceilings (`REQ-TRK-058.6`, `REQ-DAT-053.1`).
     */
    fun getBreakthroughs(): List<MmpBreakthroughInfo> {
        return MmpBenchmark.ALL.mapNotNull { benchmark ->
            val sec = benchmark.durationSeconds
            val peak = peakPowers[sec] ?: return@mapNotNull null
            val ref = referencePoints[sec] ?: return@mapNotNull null
            val plausible = PowerPhysiologyCalculator.isPlausiblePrPower(sec, peak) &&
                PowerPhysiologyCalculator.isPlausiblePrPower(sec, ref)
            if (plausible && peak > ref) {
                MmpBreakthroughInfo(
                    benchmark = benchmark,
                    sessionWatts = peak,
                    referenceWatts = ref,
                    deltaWatts = peak - ref
                )
            } else null
        }
    }
}

/**
 * Real-time vector Mean Maximal Power (MMP) curve chart composable (REQ-TRK-058.4, REQ-TRK-058.6).
 *
 * Renders an aligned logarithmic time scale (`5s..20m` by default, dynamically expanding if wider
 * durations are supplied via [MmpCurveChartMath]) with vector curve strokes and single-point markers
 * for session peak powers, current rolling duration averages, historical PR reference curve,
 * instantaneous power indicator, and transient breakthrough notifications.
 * Adheres strictly to Rule 66 (zero snapshot state writes during composition).
 */
@Composable
fun LiveMmpCurveChart(
    curveData: LiveMmpCurveData,
    modifier: Modifier = Modifier,
    referencePoints: Map<Int, Double> = emptyMap()
) {
    val effectiveCurveData = remember(curveData, referencePoints) {
        if (referencePoints.isNotEmpty() && curveData.referencePoints.isEmpty()) {
            curveData.copy(referencePoints = referencePoints)
        } else {
            curveData
        }
    }
    val breakthroughs = remember(effectiveCurveData) { effectiveCurveData.getBreakthroughs() }
    val titleText = stringResource(R.string.mmp_curve)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .height(200.dp)
            .semantics { contentDescription = titleText },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (breakthroughs.isNotEmpty()) {
                    val prSummary = breakthroughs.joinToString(" ") { b ->
                        "${b.benchmark.label} +${b.deltaWatts.roundToInt()}W"
                    }
                    Surface(
                        color = TTColor.Gold.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "${stringResource(R.string.mmp_breakthrough_pr)} $prSummary",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                } else if (effectiveCurveData.referencePoints.isNotEmpty()) {
                    val windowShortLabel = mmpPrWindowShortLabel(effectiveCurveData.referenceWindow)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.testTag("live_mmp_ref_window_badge")
                    ) {
                        Text(
                            text = stringResource(R.string.live_mmp_ref_window_badge, windowShortLabel),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Box(modifier = Modifier.fillMaxSize()) {
                LiveMmpCurveCanvas(
                    curveData = effectiveCurveData,
                    breakthroughs = breakthroughs,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun LiveMmpCurveCanvas(
    curveData: LiveMmpCurveData,
    breakthroughs: List<MmpBreakthroughInfo>,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.tertiary
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceColor = MaterialTheme.colorScheme.surface

    val xAxisPaint = remember(density, onSurfaceVariantColor) {
        Paint().apply {
            color = onSurfaceVariantColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }

    val yAxisPaint = remember(density, onSurfaceVariantColor) {
        Paint().apply {
            color = onSurfaceVariantColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
        }
    }

    val valuePaint = remember(density, primaryColor) {
        Paint().apply {
            color = primaryColor.toArgb()
            textSize = with(density) { 9.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    val breakthroughDurations = remember(breakthroughs) {
        breakthroughs.map { it.benchmark.durationSeconds }.toSet()
    }

    Canvas(modifier = modifier) {
        val leftPadding = 38.dp.toPx()
        val rightPadding = 16.dp.toPx()
        val topPadding = 18.dp.toPx()
        val bottomPadding = 20.dp.toPx()

        val plotWidth = (size.width - leftPadding - rightPadding).coerceAtLeast(1f)
        val plotHeight = (size.height - topPadding - bottomPadding).coerceAtLeast(1f)
        val plotRight = leftPadding + plotWidth
        val plotBottom = topPadding + plotHeight

        val plottedDurations = buildList {
            curveData.peakPowers.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
            curveData.rollingMeans.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
            curveData.referencePoints.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
        }
        val bounds = MmpCurveChartMath.resolveXAxisBounds(plottedDurations)
        val axisTicks = MmpCurveChartMath.resolveAxisTicks(bounds)
        val maxWatts = MmpCurveChartMath.resolveYAxisMaxWatts(
            curveData.peakPowers.values,
            curveData.rollingMeans.values,
            curveData.referencePoints.values,
            instantaneousPower = curveData.instantaneousPower
        )

        fun toOffset(point: MmpPlotPoint): Offset = Offset(
            x = leftPadding + point.normX * plotWidth,
            y = topPadding + (1f - point.normY) * plotHeight
        )

        // Horizontal grid lines (Y-axis)
        val ySteps = 3
        for (i in 0..ySteps) {
            val frac = i.toFloat() / ySteps
            val y = topPadding + (1f - frac) * plotHeight
            val wattsLabel = "${(frac * maxWatts).roundToInt()}W"

            drawLine(
                color = outlineColor.copy(alpha = 0.4f),
                start = Offset(leftPadding, y),
                end = Offset(plotRight, y),
                strokeWidth = 1.dp.toPx()
            )

            drawContext.canvas.nativeCanvas.drawText(
                wattsLabel,
                leftPadding - 4.dp.toPx(),
                y + 3.dp.toPx(),
                yAxisPaint
            )
        }

        // Benchmark duration vertical grid lines & edge-clamped X-axis labels
        axisTicks.forEach { tick ->
            val frac = MmpCurveChartMath.durationToLogFraction(
                tick.durationSeconds,
                bounds.minDurationSec,
                bounds.maxDurationSec
            )
            val x = leftPadding + frac * plotWidth

            drawLine(
                color = outlineColor.copy(alpha = 0.35f),
                start = Offset(x, topPadding),
                end = Offset(x, plotBottom),
                strokeWidth = 1.dp.toPx()
            )

            val halfLabel = xAxisPaint.measureText(tick.label) / 2f
            val labelX = x.coerceIn(leftPadding + halfLabel, (size.width - halfLabel - 2.dp.toPx()).coerceAtLeast(leftPadding + halfLabel))
            drawContext.canvas.nativeCanvas.drawText(
                tick.label,
                labelX,
                size.height - 4.dp.toPx(),
                xAxisPaint
            )
        }

        // 0. Historical PR Reference Curve (Dashed polyline for >=2 points + single-point dot support)
        val refPoints = MmpCurveChartMath.mapSeriesToNormalizedPoints(curveData.referencePoints, bounds, maxWatts)
        if (refPoints.size >= 2) {
            val refPath = Path().apply {
                val first = toOffset(refPoints.first())
                moveTo(first.x, first.y)
                for (i in 1 until refPoints.size) {
                    val pt = toOffset(refPoints[i])
                    lineTo(pt.x, pt.y)
                }
            }
            drawPath(
                path = refPath,
                color = onSurfaceVariantColor.copy(alpha = 0.55f),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            )
        }
        refPoints.forEach { point ->
            drawCircle(
                color = onSurfaceVariantColor.copy(alpha = 0.7f),
                radius = 2.5.dp.toPx(),
                center = toOffset(point)
            )
        }

        // 1. Session Peak Power Curve (gradient + stroke for >=2 points, marker + label for >=1 point)
        val peakPoints = MmpCurveChartMath.mapSeriesToNormalizedPoints(curveData.peakPowers, bounds, maxWatts)
        if (peakPoints.size >= 2) {
            val peakPath = Path().apply {
                val first = toOffset(peakPoints.first())
                moveTo(first.x, first.y)
                for (i in 1 until peakPoints.size) {
                    val pt = toOffset(peakPoints[i])
                    lineTo(pt.x, pt.y)
                }
            }
            val firstOffset = toOffset(peakPoints.first())
            val lastOffset = toOffset(peakPoints.last())
            val fillPath = Path().apply {
                addPath(peakPath)
                lineTo(lastOffset.x, plotBottom)
                lineTo(firstOffset.x, plotBottom)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.25f), primaryColor.copy(alpha = 0.02f)),
                    startY = topPadding,
                    endY = plotBottom
                )
            )
            drawPath(
                path = peakPath,
                color = primaryColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        peakPoints.forEach { point ->
            val offset = toOffset(point)
            val isBreakthrough = point.durationSeconds in breakthroughDurations

            if (isBreakthrough) {
                drawCircle(
                    color = TTColor.Gold.copy(alpha = 0.5f),
                    radius = 7.dp.toPx(),
                    center = offset
                )
            }

            drawCircle(
                color = if (isBreakthrough) TTColor.Gold else primaryColor,
                radius = 4.dp.toPx(),
                center = offset
            )
            drawCircle(
                color = surfaceColor,
                radius = 2.dp.toPx(),
                center = offset
            )

            val label = "${point.watts.roundToInt()}W"
            val halfLabel = valuePaint.measureText(label) / 2f
            val minLabelX = leftPadding + halfLabel + 2.dp.toPx()
            val maxLabelX = (size.width - halfLabel - 2.dp.toPx()).coerceAtLeast(minLabelX)
            val labelX = offset.x.coerceIn(minLabelX, maxLabelX)
            val textY = (offset.y - 7.dp.toPx()).coerceAtLeast(topPadding - 3.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText(
                label,
                labelX,
                textY,
                valuePaint
            )
        }

        // 2. Rolling Means Curve (stroke for >=2 points + single-point dot rendered immediately in minute 1)
        val rollingPoints = MmpCurveChartMath.mapSeriesToNormalizedPoints(curveData.rollingMeans, bounds, maxWatts)
        if (rollingPoints.size >= 2) {
            val rollingPath = Path().apply {
                val first = toOffset(rollingPoints.first())
                moveTo(first.x, first.y)
                for (i in 1 until rollingPoints.size) {
                    val pt = toOffset(rollingPoints[i])
                    lineTo(pt.x, pt.y)
                }
            }
            drawPath(
                path = rollingPath,
                color = secondaryColor.copy(alpha = 0.85f),
                style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        rollingPoints.forEach { point ->
            drawCircle(
                color = secondaryColor,
                radius = 3.dp.toPx(),
                center = toOffset(point)
            )
        }

        // 3. Instantaneous (1s) Live Power Spine Indicator (visible immediately without X-axis dead zone)
        val instantWatts = curveData.instantaneousPower
        if (instantWatts != null && instantWatts.isFinite() && instantWatts > 0.0) {
            val fracY = (instantWatts / maxWatts).toFloat().coerceIn(0f, 1f)
            val y = topPadding + (1f - fracY) * plotHeight
            drawCircle(
                color = secondaryColor.copy(alpha = 0.85f),
                radius = 3.dp.toPx(),
                center = Offset(leftPadding, y)
            )
        }
    }
}

@Composable
private fun mmpPrWindowShortLabel(window: MmpPrReferenceWindow): String = when (window) {
    MmpPrReferenceWindow.LAST_42_DAYS -> stringResource(R.string.workout_mmp_ref_42_days_short)
    MmpPrReferenceWindow.LAST_90_DAYS -> stringResource(R.string.workout_mmp_ref_90_days_short)
    MmpPrReferenceWindow.LAST_12_MONTHS -> stringResource(R.string.workout_mmp_ref_12_months_short)
    MmpPrReferenceWindow.ALL_TIME -> stringResource(R.string.workout_mmp_ref_all_time_short)
}

/**
 * Reusable Material 3 `SingleChoiceSegmentedButtonRow` (`36.dp` height, `icon = {}`, `maxLines = 1`)
 * selecting the persisted MMP PR reference window inside `SensorGridScreen` Tab Configuration
 * (`REQ-DAT-053.4`, `docs/design_guidelines.md` §1.1 & §1.4).
 */
@Composable
fun MmpPrReferenceWindowSelector(
    selectedWindow: MmpPrReferenceWindow,
    onSelectWindow: (MmpPrReferenceWindow) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        MmpPrReferenceWindow.LAST_42_DAYS to stringResource(R.string.workout_mmp_ref_42_days_short),
        MmpPrReferenceWindow.LAST_90_DAYS to stringResource(R.string.workout_mmp_ref_90_days_short),
        MmpPrReferenceWindow.LAST_12_MONTHS to stringResource(R.string.workout_mmp_ref_12_months_short),
        MmpPrReferenceWindow.ALL_TIME to stringResource(R.string.workout_mmp_ref_all_time_short)
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.config_tracking__mmp_pr_window_title),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .testTag("config_mmp_pr_window_selector")
        ) {
            options.forEachIndexed { index, (window, label) ->
                val isSelected = selectedWindow == window
                SegmentedButton(
                    selected = isSelected,
                    onClick = { onSelectWindow(window) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("config_mmp_pr_window_${window.name}")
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
}

@Preview(name = "Live MMP Populated Light", showBackground = true, widthDp = 380)
@Preview(name = "Live MMP Populated Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 380)
@Composable
private fun LiveMmpCurveChartPopulatedPreview() {
    ATrainingTrackerTheme {
        Surface {
            LiveMmpCurveChart(
                curveData = LiveMmpCurveData(
                    rollingMeans = mapOf(5 to 320.0, 60 to 275.0, 300 to 248.0, 1200 to 234.0),
                    peakPowers = mapOf(5 to 680.0, 60 to 415.0, 300 to 315.0, 1200 to 258.0),
                    instantaneousPower = 290.0,
                    referencePoints = mapOf(5 to 650.0, 60 to 430.0, 300 to 310.0, 1200 to 265.0)
                ),
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Preview(name = "Live MMP First Minute Single-Point Light", showBackground = true, widthDp = 380)
@Composable
private fun LiveMmpCurveChartFirstMinutePreview() {
    ATrainingTrackerTheme {
        Surface {
            LiveMmpCurveChart(
                curveData = LiveMmpCurveData(
                    rollingMeans = mapOf(5 to 265.0),
                    peakPowers = mapOf(5 to 410.0),
                    instantaneousPower = 250.0,
                    referencePoints = mapOf(5 to 650.0, 60 to 430.0, 300 to 310.0, 1200 to 265.0)
                ),
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}
