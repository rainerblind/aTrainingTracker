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

import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.MmpCurveChartMath
import com.atrainingtracker.trainingtracker.ui.tracking.MmpPlotPoint
import com.atrainingtracker.trainingtracker.ui.tracking.MmpXAxisBounds
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure-Kotlin physiological and chart projection math for [AthleteMmpCurveCard]
 * (`REQ-SET-138.2`, `REQ-SET-138.3`, `ATT-9721`).
 *
 * Delegates all logarithmic X-axis bounds, tick mapping, and Y-axis headroom directly to shared
 * [MmpCurveChartMath] (DRY with `LiveMmpCurveChart.kt`).
 */
object AthleteMmpMath {

    const val JOULES_PER_KILOJOULE = 1000.0
    const val DEFAULT_HYPERBOLA_SAMPLES = 48

    /**
     * Evaluates the 2-parameter Critical Power hyperbola `P(t) = CP + (W'_kJ * 1000) / t` in Watts,
     * returning `null` when any input is non-finite or non-positive (`REQ-SET-138.3`).
     */
    fun computeCpHyperbolaWatts(
        durationSeconds: Double,
        cpWatts: Double,
        wPrimeKj: Double
    ): Double? {
        if (!durationSeconds.isFinite() || durationSeconds <= 0.0) return null
        if (!cpWatts.isFinite() || cpWatts <= 0.0) return null
        if (!wPrimeKj.isFinite() || wPrimeKj <= 0.0) return null
        val watts = cpWatts + (wPrimeKj * JOULES_PER_KILOJOULE) / durationSeconds
        return watts.takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Samples `(normX, watts)` pairs across [bounds] for the optional CP/W' theoretical hyperbola
     * overlay using [MmpCurveChartMath.logFractionToDuration]. Returns an empty list whenever
     * `enableCriticalPowerModel == false` or either `cpWatts` / `wPrimeKj` is unset, non-finite, or `<= 0`.
     */
    fun sampleCpHyperbolaCurve(
        bounds: MmpXAxisBounds,
        cpWatts: Double?,
        wPrimeKj: Double?,
        enableCriticalPowerModel: Boolean,
        sampleCount: Int = DEFAULT_HYPERBOLA_SAMPLES
    ): List<Pair<Float, Double>> {
        if (!enableCriticalPowerModel) return emptyList()
        if (cpWatts == null || wPrimeKj == null) return emptyList()
        if (!cpWatts.isFinite() || cpWatts <= 0.0) return emptyList()
        if (!wPrimeKj.isFinite() || wPrimeKj <= 0.0) return emptyList()

        val steps = sampleCount.coerceAtLeast(2)
        return buildList(steps) {
            for (i in 0 until steps) {
                val frac = i.toFloat() / (steps - 1).toFloat()
                val durationSec = MmpCurveChartMath.logFractionToDuration(
                    fraction = frac,
                    minSec = bounds.minDurationSec,
                    maxSec = bounds.maxDurationSec
                )
                val watts = computeCpHyperbolaWatts(durationSec, cpWatts, wPrimeKj)
                if (watts != null) {
                    add(frac to watts)
                }
            }
        }
    }

    /**
     * Computes power-to-weight (`W/kg`) when both [watts] and [athleteWeightKg] are strictly finite and positive.
     */
    fun computeBenchmarkWPerKg(watts: Double, athleteWeightKg: Double?): Double? {
        if (!watts.isFinite() || watts <= 0.0) return null
        if (athleteWeightKg == null || !athleteWeightKg.isFinite() || athleteWeightKg <= 0.0) return null
        return (watts / athleteWeightKg).takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Returns `true` when the dashed All-Time PR reference overlay should be rendered alongside the
     * solid selected-period curve (omitting a redundant duplicate when [MmpTimeWindow.ALL_TIME] is selected).
     */
    fun shouldShowAllTimeReferenceOverlay(
        selectedWindow: MmpTimeWindow,
        allTimeBenchmarks: List<AthleteMmpBenchmark>
    ): Boolean = selectedWindow != MmpTimeWindow.ALL_TIME && allTimeBenchmarks.isNotEmpty()
}

/**
 * Interactive Mean-Maximal Power (MMP) Curve Card for **Fitness & Physiology** (`AthleteProfileScreen`),
 * styled consistently with [PerformanceManagementChartCard] and [CardioPowerTrendsCard]
 * (`REQ-SET-138`, `ATT-9721`).
 *
 * Features:
 * - 4 single-line time-window selector pills (`42d`, `YTD`, `12m`, `All-Time`)
 * - Selected period solid curve + gradient fill vs. dashed All-Time PR reference curve
 * - Optional plot-clipped Critical Power / W' hyperbola `P(t) = CP + (W'_kJ * 1000) / t`
 * - 4-column benchmark attribution strip (`5s`, `1m`, `5m`, `20m`) showing Watts, optional `W/kg`,
 *   record date, and 1-tap navigation to the record-setting workout detail screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AthleteMmpCurveCard(
    selectedWindow: MmpTimeWindow,
    selectedBenchmarks: List<AthleteMmpBenchmark>,
    allTimeBenchmarks: List<AthleteMmpBenchmark>,
    athleteWeightKg: Double?,
    enableCriticalPowerModel: Boolean,
    cpWatts: Double?,
    wPrimeKj: Double?,
    onSelectWindow: (MmpTimeWindow) -> Unit,
    onBenchmarkClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentLocale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val hasCpOverlay = remember(enableCriticalPowerModel, cpWatts, wPrimeKj) {
        enableCriticalPowerModel &&
            cpWatts != null && cpWatts.isFinite() && cpWatts > 0.0 &&
            wPrimeKj != null && wPrimeKj.isFinite() && wPrimeKj > 0.0
    }
    val showAllTimeDashedOverlay = remember(selectedWindow, allTimeBenchmarks) {
        AthleteMmpMath.shouldShowAllTimeReferenceOverlay(selectedWindow, allTimeBenchmarks)
    }

    val selectedWindowLabel = mmpWindowLabel(selectedWindow)
    val allTimeLabel = stringResource(R.string.athlete_profile_mmp_legend_all_time)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("athlete_mmp_curve_card"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.athlete_profile_mmp_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Time-Window Selector Pills (Rule 38: compact non-wrapping single-line pills)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("athlete_mmp_window_selector"),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val windowOptions = listOf(
                    MmpTimeWindow.LAST_42_DAYS to stringResource(R.string.athlete_profile_mmp_window_42d),
                    MmpTimeWindow.YEAR_TO_DATE to stringResource(R.string.athlete_profile_mmp_window_ytd),
                    MmpTimeWindow.LAST_12_MONTHS to stringResource(R.string.athlete_profile_mmp_window_12m),
                    MmpTimeWindow.ALL_TIME to stringResource(R.string.athlete_profile_mmp_window_all)
                )
                windowOptions.forEach { (window, label) ->
                    CompactSelectorPill(
                        label = label,
                        selected = selectedWindow == window,
                        onClick = { onSelectWindow(window) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("athlete_mmp_window_${window.name}")
                    )
                }
            }

            // Compact Responsive Legend
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("athlete_mmp_chart_legend"),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MmpLegendItem(
                    color = MaterialTheme.colorScheme.primary,
                    label = if (selectedWindow == MmpTimeWindow.ALL_TIME) allTimeLabel else selectedWindowLabel,
                    dashed = false,
                    testTag = "athlete_mmp_legend_selected"
                )
                if (showAllTimeDashedOverlay) {
                    MmpLegendItem(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        label = allTimeLabel,
                        dashed = true,
                        testTag = "athlete_mmp_legend_all_time"
                    )
                }
                if (hasCpOverlay && cpWatts != null && wPrimeKj != null) {
                    MmpLegendItem(
                        color = TTColor.PmcTsbAmber,
                        label = stringResource(
                            R.string.athlete_profile_mmp_legend_cp_model,
                            cpWatts.roundToInt(),
                            wPrimeKj
                        ),
                        dashed = true,
                        testTag = "athlete_mmp_legend_cp_model"
                    )
                }
            }

            // Logarithmic MMP Canvas reusing shared MmpCurveChartMath
            AthleteMmpCurveCanvas(
                selectedBenchmarks = selectedBenchmarks,
                allTimeBenchmarks = allTimeBenchmarks,
                showAllTimeDashedOverlay = showAllTimeDashedOverlay,
                enableCriticalPowerModel = hasCpOverlay,
                cpWatts = cpWatts,
                wPrimeKj = wPrimeKj,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .testTag("athlete_mmp_chart_canvas")
            )

            if (selectedBenchmarks.isEmpty() && allTimeBenchmarks.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.athlete_profile_mmp_period_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("athlete_mmp_period_empty_hint")
                )
            }

            // 4-Column Benchmark Attribution Strip (5s, 1m, 5m, 20m)
            val benchmarkByDuration = remember(selectedBenchmarks) {
                selectedBenchmarks.associateBy { it.durationSeconds }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .testTag("athlete_mmp_benchmark_strip"),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AthleteMmpBenchmarkQueries.BENCHMARK_DURATIONS_SEC.forEach { durationSec ->
                    val benchmark = benchmarkByDuration[durationSec]
                    MmpBenchmarkTile(
                        durationLabel = MmpCurveChartMath.formatDurationLabel(durationSec),
                        benchmark = benchmark,
                        athleteWeightKg = athleteWeightKg,
                        locale = currentLocale,
                        onClick = if (benchmark != null && benchmark.workoutId > 0L) {
                            { onBenchmarkClick(benchmark.workoutId) }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("athlete_mmp_benchmark_${durationSec}s")
                    )
                }
            }

            if (selectedBenchmarks.any { it.workoutId > 0L }) {
                Text(
                    text = stringResource(R.string.athlete_profile_mmp_tap_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun mmpWindowLabel(window: MmpTimeWindow): String = when (window) {
    MmpTimeWindow.LAST_42_DAYS -> stringResource(R.string.athlete_profile_mmp_window_42d)
    MmpTimeWindow.YEAR_TO_DATE -> stringResource(R.string.athlete_profile_mmp_window_ytd)
    MmpTimeWindow.LAST_12_MONTHS -> stringResource(R.string.athlete_profile_mmp_window_12m)
    MmpTimeWindow.ALL_TIME -> stringResource(R.string.athlete_profile_mmp_window_all)
}

@Composable
private fun MmpLegendItem(
    color: Color,
    label: String,
    dashed: Boolean,
    testTag: String
) {
    Row(
        modifier = Modifier.testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (dashed) {
            Canvas(modifier = Modifier.size(width = 14.dp, height = 4.dp)) {
                drawLine(
                    color = color,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(width = 14.dp, height = 3.dp)
                    .background(color = color, shape = RoundedCornerShape(2.dp))
            )
        }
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
private fun MmpBenchmarkTile(
    durationLabel: String,
    benchmark: AthleteMmpBenchmark?,
    athleteWeightKg: Double?,
    locale: Locale,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val isClickable = onClick != null
    val wPerKg = remember(benchmark, athleteWeightKg) {
        benchmark?.let { AthleteMmpMath.computeBenchmarkWPerKg(it.peakWatts, athleteWeightKg) }
    }
    val wattsText = benchmark?.let { "${it.peakWatts.roundToInt()} W" } ?: "—"
    val dateText = benchmark?.takeIf { it.timestampMs > 0L }?.let {
        AthleteMetricsPlotMath.formatShortDate(it.timestampMs, locale)
    } ?: ""

    val accessibilityLabel = if (benchmark != null) {
        stringResource(
            R.string.athlete_profile_mmp_benchmark_cd,
            durationLabel,
            benchmark.peakWatts.roundToInt(),
            benchmark.workoutName.ifBlank { dateText }
        )
    } else {
        "$durationLabel: —"
    }

    val tileModifier = modifier
        .semantics { contentDescription = accessibilityLabel }
        .let { base ->
            if (onClick != null) base.clickable(onClick = onClick) else base
        }

    Surface(
        modifier = tileModifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
        border = BorderStroke(
            width = 1.dp,
            color = if (isClickable) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = durationLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                if (isClickable) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                        modifier = Modifier.size(10.dp)
                    )
                }
            }

            Text(
                text = wattsText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            if (wPerKg != null) {
                Text(
                    text = "${AthleteMetricsPlotMath.formatPowerToWeightValue(wPerKg, locale)} W/kg",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }

            if (dateText.isNotEmpty()) {
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun AthleteMmpCurveCanvas(
    selectedBenchmarks: List<AthleteMmpBenchmark>,
    allTimeBenchmarks: List<AthleteMmpBenchmark>,
    showAllTimeDashedOverlay: Boolean,
    enableCriticalPowerModel: Boolean,
    cpWatts: Double?,
    wPrimeKj: Double?,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val cpModelColor = TTColor.PmcTsbAmber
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
            textSize = with(density) { 9.5.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    val selectedSeries = remember(selectedBenchmarks) {
        selectedBenchmarks.associate { it.durationSeconds to it.peakWatts }
    }
    val allTimeSeries = remember(allTimeBenchmarks) {
        allTimeBenchmarks.associate { it.durationSeconds to it.peakWatts }
    }

    Canvas(modifier = modifier) {
        val leftPadding = 40.dp.toPx()
        val rightPadding = 16.dp.toPx()
        val topPadding = 18.dp.toPx()
        val bottomPadding = 22.dp.toPx()

        val plotWidth = (size.width - leftPadding - rightPadding).coerceAtLeast(1f)
        val plotHeight = (size.height - topPadding - bottomPadding).coerceAtLeast(1f)
        val plotRight = leftPadding + plotWidth
        val plotBottom = topPadding + plotHeight

        val plottedDurations = buildList {
            selectedSeries.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
            allTimeSeries.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
        }
        val bounds = MmpCurveChartMath.resolveXAxisBounds(plottedDurations)
        val axisTicks = MmpCurveChartMath.resolveAxisTicks(bounds)
        val maxWatts = MmpCurveChartMath.resolveYAxisMaxWatts(
            selectedSeries.values,
            allTimeSeries.values
        )

        fun toOffset(point: MmpPlotPoint): Offset = Offset(
            x = leftPadding + point.normX * plotWidth,
            y = topPadding + (1f - point.normY) * plotHeight
        )

        // 1. Y-axis horizontal gridlines & labels
        val ySteps = 3
        for (i in 0..ySteps) {
            val frac = i.toFloat() / ySteps
            val y = topPadding + (1f - frac) * plotHeight
            val wattsLabel = "${(frac * maxWatts).roundToInt()}W"

            drawLine(
                color = outlineColor.copy(alpha = 0.45f),
                start = Offset(leftPadding, y),
                end = Offset(plotRight, y),
                strokeWidth = 1.dp.toPx()
            )
            drawContext.canvas.nativeCanvas.drawText(
                wattsLabel,
                leftPadding - 4.dp.toPx(),
                y + 3.5.dp.toPx(),
                yAxisPaint
            )
        }

        // 2. X-axis logarithmic duration gridlines & edge-clamped labels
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
            val minX = leftPadding + halfLabel
            val maxX = (size.width - halfLabel - 2.dp.toPx()).coerceAtLeast(minX)
            drawContext.canvas.nativeCanvas.drawText(
                tick.label,
                x.coerceIn(minX, maxX),
                size.height - 4.dp.toPx(),
                xAxisPaint
            )
        }

        // 3. Optional CP / W' Theoretical Hyperbola Overlay (clipped strictly inside plot bounds)
        val hyperbolaSamples = AthleteMmpMath.sampleCpHyperbolaCurve(
            bounds = bounds,
            cpWatts = cpWatts,
            wPrimeKj = wPrimeKj,
            enableCriticalPowerModel = enableCriticalPowerModel
        )
        if (hyperbolaSamples.size >= 2 && maxWatts > 0.0) {
            val hyperbolaPath = Path().apply {
                hyperbolaSamples.forEachIndexed { idx, (normX, watts) ->
                    val x = leftPadding + normX * plotWidth
                    val rawNormY = (watts / maxWatts).toFloat()
                    val y = topPadding + (1f - rawNormY) * plotHeight
                    if (idx == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
            clipRect(
                left = leftPadding,
                top = topPadding,
                right = plotRight,
                bottom = plotBottom
            ) {
                drawPath(
                    path = hyperbolaPath,
                    color = cpModelColor.copy(alpha = 0.90f),
                    style = Stroke(
                        width = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 6f), 0f)
                    )
                )
            }
        }

        // 4. All-Time PR Dashed Reference Curve (shown when comparing a sub-period against All-Time)
        if (showAllTimeDashedOverlay) {
            val refPoints = MmpCurveChartMath.mapSeriesToNormalizedPoints(allTimeSeries, bounds, maxWatts)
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
                    color = onSurfaceVariantColor.copy(alpha = 0.65f),
                    style = Stroke(
                        width = 1.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                )
            }
            refPoints.forEach { point ->
                drawCircle(
                    color = onSurfaceVariantColor.copy(alpha = 0.75f),
                    radius = 2.5.dp.toPx(),
                    center = toOffset(point)
                )
            }
        }

        // 5. Selected Window Primary MMP Curve (solid stroke + vertical gradient fill + markers)
        val selectedPoints = MmpCurveChartMath.mapSeriesToNormalizedPoints(selectedSeries, bounds, maxWatts)
        if (selectedPoints.size >= 2) {
            val curvePath = Path().apply {
                val first = toOffset(selectedPoints.first())
                moveTo(first.x, first.y)
                for (i in 1 until selectedPoints.size) {
                    val pt = toOffset(selectedPoints[i])
                    lineTo(pt.x, pt.y)
                }
            }
            val firstOffset = toOffset(selectedPoints.first())
            val lastOffset = toOffset(selectedPoints.last())
            val fillPath = Path().apply {
                addPath(curvePath)
                lineTo(lastOffset.x, plotBottom)
                lineTo(firstOffset.x, plotBottom)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.24f), primaryColor.copy(alpha = 0.02f)),
                    startY = topPadding,
                    endY = plotBottom
                )
            )
            drawPath(
                path = curvePath,
                color = primaryColor,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }

        selectedPoints.forEach { point ->
            val offset = toOffset(point)
            drawCircle(
                color = primaryColor,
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
            val minLabelX = leftPadding + halfLabel + 6.dp.toPx()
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
    }
}

@Preview(showBackground = true, name = "Athlete MMP Card - Light 42d + CP/W'", widthDp = 380)
@Composable
private fun AthleteMmpCurveCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            AthleteMmpCurveCard(
                selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                selectedBenchmarks = previewRecentMmpBenchmarks(),
                allTimeBenchmarks = previewAllTimeMmpBenchmarks(),
                athleteWeightKg = 72.0,
                enableCriticalPowerModel = true,
                cpWatts = 280.0,
                wPrimeKj = 20.0,
                onSelectWindow = {},
                onBenchmarkClick = {},
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Athlete MMP Card - Dark AMOLED 42d + CP/W'", widthDp = 380)
@Composable
private fun AthleteMmpCurveCardDarkAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            AthleteMmpCurveCard(
                selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                selectedBenchmarks = previewRecentMmpBenchmarks(),
                allTimeBenchmarks = previewAllTimeMmpBenchmarks(),
                athleteWeightKg = 72.0,
                enableCriticalPowerModel = true,
                cpWatts = 280.0,
                wPrimeKj = 20.0,
                onSelectWindow = {},
                onBenchmarkClick = {},
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

private fun previewRecentMmpBenchmarks(): List<AthleteMmpBenchmark> = listOf(
    AthleteMmpBenchmark(5, 710.0, 101L, "Evening Sprint Ride", 1_789_000_000_000L),
    AthleteMmpBenchmark(60, 425.0, 102L, "Hill Repeats", 1_789_500_000_000L),
    AthleteMmpBenchmark(300, 325.0, 103L, "VO2max Intervals", 1_790_000_000_000L),
    AthleteMmpBenchmark(1200, 282.0, 104L, "20m FTP Test", 1_790_500_000_000L)
)

private fun previewAllTimeMmpBenchmarks(): List<AthleteMmpBenchmark> = listOf(
    AthleteMmpBenchmark(5, 780.0, 51L, "Summer Criterium", 1_775_000_000_000L),
    AthleteMmpBenchmark(60, 460.0, 52L, "KOM Attempt", 1_778_000_000_000L),
    AthleteMmpBenchmark(300, 345.0, 53L, "Alpine Climb", 1_780_000_000_000L),
    AthleteMmpBenchmark(1200, 295.0, 54L, "Season Peak TT", 1_782_000_000_000L)
)
