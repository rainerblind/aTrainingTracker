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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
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
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.components.drawMmpDensityHeatmap
import com.atrainingtracker.trainingtracker.ui.components.drawMmpMedianCurve
import com.atrainingtracker.trainingtracker.ui.components.drawMmpScrubOverlay
import com.atrainingtracker.trainingtracker.ui.components.rememberMmpDensityHeatmapBitmap
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.MmpCurveChartMath
import com.atrainingtracker.trainingtracker.ui.tracking.MmpPlotPoint
import com.atrainingtracker.trainingtracker.ui.tracking.MmpXAxisBounds
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Interactive scrub readout at an inspected duration on [AthleteMmpCurveCard]
 * (`REQ-SET-140.2`, `ATT-9821`).
 */
data class AthleteMmpScrubReadout(
    val durationSeconds: Int,
    val durationLabel: String,
    val maxWatts: Double,
    val maxRoundedWatts: Int,
    val maxWPerKg: Double?,
    val medianWatts: Double?,
    val medianRoundedWatts: Int?,
    val medianWPerKg: Double?,
    val sampleCount: Int
)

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

    /**
     * Resolves an interactive tap/scrub readout at [durationSec] in log-duration space across
     * [selectedBenchmarks] and optional longitudinal [densityGrid] (`REQ-SET-140.2`, `ATT-9821`).
     *
     * Snaps cleanly to canonical anchor durations (`5s`, `1m`, `5m`, `20m`) when within 3% log
     * distance, includes exact P50 median & workout sample count `n` when [includeMedian] is `true`
     * and [durationSec] falls within [densityGrid]'s covered duration span, and returns `null` if
     * no valid power data exists for the selected period.
     */
    fun resolveScrubReadout(
        durationSec: Double,
        selectedBenchmarks: List<AthleteMmpBenchmark>,
        densityGrid: MmpDensityGrid?,
        athleteWeightKg: Double?,
        includeMedian: Boolean
    ): AthleteMmpScrubReadout? {
        if (!durationSec.isFinite() || durationSec <= 0.0) return null

        val sortedBenchmarks = selectedBenchmarks
            .filter { it.durationSeconds > 0 && it.peakWatts.isFinite() && it.peakWatts > 0.0 }
            .sortedBy { it.durationSeconds }
        val activeGrid = densityGrid?.takeIf { it.isAvailable && it.durationsSec.isNotEmpty() }
        if (sortedBenchmarks.isEmpty() && activeGrid == null) return null

        val gridReadout = activeGrid
            ?.takeIf {
                durationSec >= it.minDurationSec.toDouble() - 1e-6 &&
                    durationSec <= it.maxDurationSec.toDouble() + 1e-6
            }
            ?.lookupAtDuration(durationSec)

        val (resolvedDurSec, resolvedMaxW) = if (sortedBenchmarks.isNotEmpty()) {
            interpolateBenchmarksInLogSpace(sortedBenchmarks, durationSec)
        } else {
            val fallback = gridReadout ?: activeGrid?.lookupAtDuration(durationSec) ?: return null
            fallback.durationSeconds to fallback.maxWatts
        }

        if (!resolvedMaxW.isFinite() || resolvedMaxW <= 0.0) return null

        val resolvedMedianW = if (includeMedian) {
            gridReadout?.medianWatts?.takeIf { it.isFinite() && it > 0.0 }
        } else {
            null
        }
        val sampleCount = if (includeMedian) (gridReadout?.sampleCount ?: 0) else 0

        return AthleteMmpScrubReadout(
            durationSeconds = resolvedDurSec,
            durationLabel = MmpCurveChartMath.formatDurationLabel(resolvedDurSec),
            maxWatts = resolvedMaxW,
            maxRoundedWatts = resolvedMaxW.roundToInt(),
            maxWPerKg = computeBenchmarkWPerKg(resolvedMaxW, athleteWeightKg),
            medianWatts = resolvedMedianW,
            medianRoundedWatts = resolvedMedianW?.roundToInt(),
            medianWPerKg = resolvedMedianW?.let { computeBenchmarkWPerKg(it, athleteWeightKg) },
            sampleCount = sampleCount
        )
    }

    private fun interpolateBenchmarksInLogSpace(
        sortedBenchmarks: List<AthleteMmpBenchmark>,
        durationSec: Double
    ): Pair<Int, Double> {
        val first = sortedBenchmarks.first()
        val last = sortedBenchmarks.last()
        if (sortedBenchmarks.size == 1 || durationSec <= first.durationSeconds.toDouble()) {
            return first.durationSeconds to first.peakWatts
        }
        if (durationSec >= last.durationSeconds.toDouble()) {
            return last.durationSeconds to last.peakWatts
        }
        var lo = 0
        var hi = sortedBenchmarks.lastIndex
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (sortedBenchmarks[mid].durationSeconds.toDouble() <= durationSec) lo = mid else hi = mid
        }
        val bLo = sortedBenchmarks[lo]
        val bHi = sortedBenchmarks[hi]
        val logLo = ln(bLo.durationSeconds.toDouble())
        val logHi = ln(bHi.durationSeconds.toDouble())
        val t = if (logHi > logLo) {
            ((ln(durationSec) - logLo) / (logHi - logLo)).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val effectiveT = when {
            t <= 0.03 -> 0.0
            t >= 0.97 -> 1.0
            else -> t
        }
        val snappedDur = when {
            t <= 0.03 -> bLo.durationSeconds
            t >= 0.97 -> bHi.durationSeconds
            else -> AthleteMetricsPlotMath.safeRoundToIntOrNull(durationSec)
                ?.coerceIn(bLo.durationSeconds, bHi.durationSeconds) ?: bLo.durationSeconds
        }
        val interpWatts = bLo.peakWatts + effectiveT * (bHi.peakWatts - bLo.peakWatts)
        return snappedDur to interpWatts
    }

    internal const val TAP_TOGGLE_LOG_FRACTION_THRESHOLD = 0.04f

    /**
     * Resolves the next inspected duration after a short tap on [AthleteMmpCurveCanvas] (`REQ-SET-140.2`, `ATT-10037`):
     * selects [tappedDurationSec], or returns `null` to toggle off the inspection readout when
     * re-tapping within [TAP_TOGGLE_LOG_FRACTION_THRESHOLD] of the currently inspected duration.
     */
    fun resolveNextTapDuration(
        currentDurationSec: Int?,
        tappedDurationSec: Double,
        bounds: MmpXAxisBounds
    ): Double? {
        if (!tappedDurationSec.isFinite() || tappedDurationSec <= 0.0) return null
        val shouldToggleOff = currentDurationSec != null && currentDurationSec > 0 && run {
            val currentFrac = MmpCurveChartMath.durationToLogFraction(
                currentDurationSec,
                bounds.minDurationSec,
                bounds.maxDurationSec
            )
            val tappedFrac = MmpCurveChartMath.durationToLogFraction(
                tappedDurationSec.roundToInt().coerceAtLeast(1),
                bounds.minDurationSec,
                bounds.maxDurationSec
            )
            abs(currentFrac - tappedFrac) <= TAP_TOGGLE_LOG_FRACTION_THRESHOLD
        }
        return if (shouldToggleOff) null else tappedDurationSec
    }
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
    modifier: Modifier = Modifier,
    densityGrid: MmpDensityGrid? = null,
    showDensityHeatmap: Boolean? = null,
    onShowDensityHeatmapChange: ((Boolean) -> Unit)? = null
) {
    val currentLocale = LocalConfiguration.current.safePrimaryLocale()
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val densityPalette = remember(isDarkSurface) { TTColor.resolveMmpDensityRamp(isDarkSurface) }

    var internalShowDensity by remember { mutableStateOf(showDensityHeatmap ?: true) }
    val activeShowDensity = showDensityHeatmap ?: internalShowDensity
    val setShowDensity: (Boolean) -> Unit = { enabled ->
        internalShowDensity = enabled
        onShowDensityHeatmapChange?.invoke(enabled)
    }

    val densityAvailable = densityGrid?.isAvailable == true
    val densityActive = densityAvailable && activeShowDensity

    var scrubbedDurationSec by remember(selectedWindow) { mutableStateOf<Double?>(null) }
    val scrubReadout = remember(
        scrubbedDurationSec,
        selectedBenchmarks,
        densityGrid,
        athleteWeightKg,
        densityActive
    ) {
        scrubbedDurationSec?.let { dur ->
            AthleteMmpMath.resolveScrubReadout(
                durationSec = dur,
                selectedBenchmarks = selectedBenchmarks,
                densityGrid = densityGrid,
                athleteWeightKg = athleteWeightKg,
                includeMedian = densityActive
            )
        }
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.athlete_profile_mmp_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (densityAvailable) {
                    AthleteMmpDensityTogglePill(
                        enabled = activeShowDensity,
                        isDarkSurface = isDarkSurface,
                        onToggle = { setShowDensity(!activeShowDensity) },
                        modifier = Modifier.testTag("athlete_mmp_density_toggle")
                    )
                }
            }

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
                if (densityActive) {
                    MmpLegendItem(
                        color = densityPalette.medianStrokeColor,
                        label = stringResource(R.string.workout_mmp_legend_median),
                        dashed = true,
                        testTag = "athlete_mmp_legend_median"
                    )
                    MmpDensityGradientLegendItem(
                        rampColors = listOf(
                            densityPalette.lowColor.copy(alpha = 0.45f),
                            densityPalette.midColor.copy(alpha = 0.80f),
                            densityPalette.highColor
                        ),
                        label = stringResource(R.string.workout_mmp_density_toggle),
                        testTag = "athlete_mmp_legend_density"
                    )
                }
                if (showAllTimeDashedOverlay) {
                    MmpLegendItem(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        label = allTimeLabel,
                        dashed = true,
                        testTag = "athlete_mmp_legend_all_time"
                    )
                }
                val safeCp = cpWatts?.takeIf { it.isFinite() }
                val safeWPrime = wPrimeKj?.takeIf { it.isFinite() }
                if (hasCpOverlay && safeCp != null && safeWPrime != null) {
                    MmpLegendItem(
                        color = TTColor.PmcTsbAmber,
                        label = stringResource(
                            R.string.athlete_profile_mmp_legend_cp_model,
                            safeCp.roundToInt(),
                            safeWPrime
                        ),
                        dashed = true,
                        testTag = "athlete_mmp_legend_cp_model"
                    )
                }
            }

            // Interactive Tap/Scrub Readout Bar (positioned ABOVE Canvas to avoid finger occlusion, Rule 8.5)
            if (scrubReadout != null) {
                AthleteMmpScrubReadoutBar(
                    readout = scrubReadout,
                    maxColor = MaterialTheme.colorScheme.primary,
                    medianColor = densityPalette.medianStrokeColor,
                    onDismiss = { scrubbedDurationSec = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("athlete_mmp_scrub_readout")
                )
            }

            // Logarithmic MMP Canvas reusing shared MmpCurveChartMath & MmpDensityHeatmapRenderer
            AthleteMmpCurveCanvas(
                selectedBenchmarks = selectedBenchmarks,
                allTimeBenchmarks = allTimeBenchmarks,
                showAllTimeDashedOverlay = showAllTimeDashedOverlay,
                enableCriticalPowerModel = hasCpOverlay,
                cpWatts = cpWatts,
                wPrimeKj = wPrimeKj,
                densityGrid = densityGrid,
                showDensityHeatmap = densityActive,
                isDarkSurface = isDarkSurface,
                medianLineColor = densityPalette.medianStrokeColor,
                scrubReadout = scrubReadout,
                onScrubDurationChange = { scrubbedDurationSec = it },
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
private fun MmpDensityGradientLegendItem(
    rampColors: List<Color>,
    label: String,
    testTag: String
) {
    Row(
        modifier = Modifier.testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 18.dp, height = 7.dp)
                .background(
                    brush = Brush.horizontalGradient(colors = rampColors),
                    shape = RoundedCornerShape(3.dp)
                )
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
private fun AthleteMmpDensityTogglePill(
    enabled: Boolean,
    isDarkSurface: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = when {
        enabled && isDarkSurface -> MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
        enabled -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
    }
    val contentColor = when {
        enabled && isDarkSurface -> MaterialTheme.colorScheme.primary
        enabled -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (enabled) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.60f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { selected = enabled }
            .clickable(role = Role.Switch, onClick = onToggle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Layers,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.workout_mmp_density_toggle),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AthleteMmpScrubReadoutBar(
    readout: AthleteMmpScrubReadout,
    maxColor: Color,
    medianColor: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = readout.durationLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )

                val maxLabel = buildString {
                    append(stringResource(R.string.workout_mmp_scrub_max, readout.maxRoundedWatts))
                    readout.maxWPerKg?.let { wkg ->
                        append(" (")
                        append(stringResource(R.string.workout_mmp_w_per_kg_format, wkg))
                        append(")")
                    }
                }
                Text(
                    text = maxLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = maxColor,
                    maxLines = 1,
                    softWrap = false
                )

                readout.medianRoundedWatts?.let { medWatts ->
                    val medLabel = buildString {
                        append(stringResource(R.string.workout_mmp_scrub_median, medWatts))
                        readout.medianWPerKg?.let { wkg ->
                            append(" (")
                            append(stringResource(R.string.workout_mmp_w_per_kg_format, wkg))
                            append(")")
                        }
                    }
                    Text(
                        text = medLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = medianColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (readout.sampleCount > 0) {
                    Text(
                        text = stringResource(R.string.athlete_profile_mmp_scrub_samples, readout.sampleCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("athlete_mmp_scrub_dismiss")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.workout_mmp_scrub_dismiss_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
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
    val roundedWatts = benchmark?.let { AthleteMetricsPlotMath.safeRoundToIntOrNull(it.peakWatts) }
    val wattsText = roundedWatts?.let { stringResource(R.string.workout_mmp_watts_format, it) } ?: "—"
    val dateText = benchmark?.takeIf { it.timestampMs > 0L }?.let {
        AthleteMetricsPlotMath.formatShortDate(it.timestampMs, locale)
    }.orEmpty()
    val workoutLabel = benchmark?.workoutName.orEmpty().ifBlank { dateText }
    val accessibilityLabel = roundedWatts?.let {
        stringResource(R.string.athlete_profile_mmp_benchmark_cd, durationLabel, it, workoutLabel)
    } ?: "$durationLabel: —"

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
                    text = stringResource(
                        R.string.athlete_profile_w_per_kg_value_fmt,
                        AthleteMetricsPlotMath.formatPowerToWeightValue(wPerKg, locale)
                    ),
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
    densityGrid: MmpDensityGrid?,
    showDensityHeatmap: Boolean,
    isDarkSurface: Boolean,
    medianLineColor: Color,
    scrubReadout: AthleteMmpScrubReadout?,
    onScrubDurationChange: (Double?) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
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
    val bounds = remember(selectedSeries, allTimeSeries) {
        val plottedDurations = buildList {
            selectedSeries.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
            allTimeSeries.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
        }
        MmpCurveChartMath.resolveXAxisBounds(plottedDurations)
    }
    val axisTicks = remember(bounds) { MmpCurveChartMath.resolveAxisTicks(bounds) }
    val maxWatts = remember(selectedSeries, allTimeSeries) {
        MmpCurveChartMath.resolveYAxisMaxWatts(
            selectedSeries.values,
            allTimeSeries.values
        )
    }

    val heatmapBitmap = rememberMmpDensityHeatmapBitmap(
        grid = if (showDensityHeatmap) densityGrid else null,
        minDurationSec = bounds.minDurationSec,
        maxDurationSec = bounds.maxDurationSec,
        yAxisMaxWatts = maxWatts,
        isDarkTheme = isDarkSurface
    )

    val latestBounds by rememberUpdatedState(bounds)
    val latestOnScrub by rememberUpdatedState(onScrubDurationChange)
    val latestCurrentDurationSec by rememberUpdatedState(scrubReadout?.durationSeconds)
    val latestHaptic by rememberUpdatedState(hapticFeedback)
    val currentLocale = LocalConfiguration.current.safePrimaryLocale()
    val wattsCompactFmt = stringResource(R.string.athlete_profile_mmp_watts_compact_fmt)

    val gestureModifier = Modifier.pointerInput(Unit) {
        detectMmpTapAndLongPressScrub(
            leftPadPx = MMP_CHART_LEFT_PAD_DP.dp.toPx(),
            rightPadPx = MMP_CHART_RIGHT_PAD_DP.dp.toPx(),
            boundsProvider = { latestBounds },
            onTapDuration = { tappedDuration ->
                latestOnScrub(
                    AthleteMmpMath.resolveNextTapDuration(
                        currentDurationSec = latestCurrentDurationSec,
                        tappedDurationSec = tappedDuration,
                        bounds = latestBounds
                    )
                )
            },
            onLongPressScrubStart = { duration ->
                latestHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                latestOnScrub(duration)
            },
            onLongPressScrubMove = { duration ->
                latestOnScrub(duration)
            }
        )
    }

    Canvas(modifier = modifier.then(gestureModifier)) {
        val leftPadding = MMP_CHART_LEFT_PAD_DP.dp.toPx()
        val rightPadding = MMP_CHART_RIGHT_PAD_DP.dp.toPx()
        val topPadding = 18.dp.toPx()
        val bottomPadding = 22.dp.toPx()

        val plotWidth = (size.width - leftPadding - rightPadding).coerceAtLeast(1f)
        val plotHeight = (size.height - topPadding - bottomPadding).coerceAtLeast(1f)
        val plotRight = leftPadding + plotWidth
        val plotBottom = topPadding + plotHeight

        fun toOffset(point: MmpPlotPoint): Offset = Offset(
            x = leftPadding + point.normX * plotWidth,
            y = topPadding + (1f - point.normY) * plotHeight
        )

        // 1. Y-axis horizontal gridlines & labels
        val ySteps = 3
        for (i in 0..ySteps) {
            val frac = i.toFloat() / ySteps
            val y = topPadding + (1f - frac) * plotHeight
            val wattsLabel = String.format(
                currentLocale,
                wattsCompactFmt,
                AthleteMetricsPlotMath.safeRoundToIntOrNull(frac * maxWatts) ?: 0
            )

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

        // 3. Longitudinal 2D Peak-Density Heatmap & Dashed P50 Median Curve (REQ-SET-140.2)
        if (showDensityHeatmap && heatmapBitmap != null) {
            drawMmpDensityHeatmap(
                heatmapBitmap = heatmapBitmap,
                plotLeft = leftPadding,
                plotTop = topPadding,
                plotWidth = plotWidth,
                plotHeight = plotHeight
            )
        }
        if (showDensityHeatmap && densityGrid != null && densityGrid.isAvailable) {
            drawMmpMedianCurve(
                grid = densityGrid,
                minDurationSec = bounds.minDurationSec,
                maxDurationSec = bounds.maxDurationSec,
                yAxisMaxWatts = maxWatts,
                plotLeft = leftPadding,
                plotTop = topPadding,
                plotWidth = plotWidth,
                plotHeight = plotHeight,
                isDarkTheme = isDarkSurface
            )
        }

        // 4. Optional CP / W' Theoretical Hyperbola Overlay (clipped strictly inside plot bounds)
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

        // 5. All-Time PR Dashed Reference Curve (shown when comparing a sub-period against All-Time)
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

        // 6. Selected Window Primary MMP Curve (solid stroke + fallback gradient fill when heatmap off + markers)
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
            if (!showDensityHeatmap || heatmapBitmap == null) {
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
            }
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
            val label = AthleteMetricsPlotMath.safeRoundToIntOrNull(point.watts)
                ?.let { String.format(currentLocale, wattsCompactFmt, it) } ?: "—"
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

        // 7. Interactive Scrub Hairline + Active Max & Median Highlight Dots
        if (scrubReadout != null) {
            drawMmpScrubOverlay(
                scrubDurationSec = scrubReadout.durationSeconds,
                maxWatts = scrubReadout.maxWatts,
                medianWatts = if (showDensityHeatmap) scrubReadout.medianWatts else null,
                minDurationSec = bounds.minDurationSec,
                maxDurationSec = bounds.maxDurationSec,
                yAxisMaxWatts = maxWatts,
                plotLeft = leftPadding,
                plotTop = topPadding,
                plotWidth = plotWidth,
                plotHeight = plotHeight,
                cursorColor = onSurfaceVariantColor,
                maxDotColor = primaryColor,
                medianDotColor = medianLineColor,
                surfaceColor = surfaceColor
            )
        }
    }
}

private const val MMP_CHART_LEFT_PAD_DP = 40
private const val MMP_CHART_RIGHT_PAD_DP = 16

private enum class MmpGestureWaitOutcome {
    TAP,
    CANCELLED
}

/**
 * Non-trapping gesture handler for [AthleteMmpCurveCanvas] hosted inside `AthleteProfileScreen`'s
 * swipeable `HorizontalPager` (`REQ-SET-140.2`, `ATT-10037`):
 * - Immediate horizontal or vertical drags past `touchSlop` before `longPressTimeoutMillis` exit
 *   without consuming pointer events so parent `HorizontalPager` tab sliding and `LazyColumn`
 *   scrolling operate effortlessly.
 * - Short taps select or toggle an inspected duration point.
 * - Holding stationary past `longPressTimeoutMillis` engages continuous horizontal duration
 *   scrubbing, consuming subsequent drag events until pointer release.
 */
private suspend fun PointerInputScope.detectMmpTapAndLongPressScrub(
    leftPadPx: Float,
    rightPadPx: Float,
    boundsProvider: () -> MmpXAxisBounds,
    onTapDuration: (Double) -> Unit,
    onLongPressScrubStart: (Double) -> Unit,
    onLongPressScrubMove: (Double) -> Unit
) {
    val touchSlop = viewConfiguration.touchSlop
    val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

    fun xToDuration(x: Float): Double {
        val plotWidth = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
        val frac = ((x - leftPadPx) / plotWidth).coerceIn(0f, 1f)
        val bounds = boundsProvider()
        return MmpCurveChartMath.logFractionToDuration(
            fraction = frac,
            minSec = bounds.minDurationSec,
            maxSec = bounds.maxDurationSec
        )
    }

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val waitResult = awaitMmpTapOrLongPress(down, touchSlop, longPressTimeoutMs)
        when (waitResult) {
            MmpGestureWaitOutcome.TAP -> onTapDuration(xToDuration(down.position.x))
            MmpGestureWaitOutcome.CANCELLED -> Unit
            null -> {
                onLongPressScrubStart(xToDuration(down.position.x))
                trackMmpLongPressScrub(down.id) { posX ->
                    onLongPressScrubMove(xToDuration(posX))
                }
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.awaitMmpTapOrLongPress(
    down: PointerInputChange,
    touchSlop: Float,
    longPressTimeoutMs: Long
): MmpGestureWaitOutcome? = withTimeoutOrNull(longPressTimeoutMs) {
    var outcome: MmpGestureWaitOutcome? = null
    while (outcome == null) {
        val event = awaitPointerEvent()
        val tracked = event.changes.firstOrNull { it.id == down.id }
        val pressedCount = event.changes.count { it.pressed }
        val movedDistance = tracked?.let { (it.position - down.position).getDistance() } ?: Float.MAX_VALUE
        outcome = when {
            tracked == null || !tracked.pressed -> {
                if (tracked != null && !tracked.isConsumed && movedDistance <= touchSlop) {
                    MmpGestureWaitOutcome.TAP
                } else {
                    MmpGestureWaitOutcome.CANCELLED
                }
            }
            pressedCount > 1 || tracked.isConsumed || movedDistance > touchSlop -> MmpGestureWaitOutcome.CANCELLED
            else -> null
        }
    }
    outcome
}

private suspend fun AwaitPointerEventScope.trackMmpLongPressScrub(
    pointerId: PointerId,
    onMoveX: (Float) -> Unit
) {
    var active = true
    while (active) {
        val event = awaitPointerEvent()
        val tracked = event.changes.firstOrNull { it.id == pointerId }
        if (tracked == null || !tracked.pressed) {
            active = false
        } else {
            tracked.consume()
            onMoveX(tracked.position.x)
        }
    }
}

@Preview(showBackground = true, name = "Athlete MMP Card - Light 42d + Density + CP/W'", widthDp = 380)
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
                densityGrid = previewLongitudinalDensityGrid(),
                showDensityHeatmap = true,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Athlete MMP Card - Dark AMOLED 42d + Density + CP/W'", widthDp = 380)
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
                densityGrid = previewLongitudinalDensityGrid(),
                showDensityHeatmap = true,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

private fun previewLongitudinalDensityGrid(): MmpDensityGrid =
    MmpDensityCalculator.computeGridFromDurationSamples(
        samplesByDurationSec = mapOf(
            5 to listOf(520.0, 540.0, 545.0, 550.0, 555.0, 560.0, 570.0, 590.0, 620.0, 650.0, 710.0),
            60 to listOf(310.0, 325.0, 330.0, 335.0, 340.0, 345.0, 350.0, 360.0, 375.0, 395.0, 425.0),
            300 to listOf(232.0, 236.0, 238.0, 240.0, 240.0, 242.0, 244.0, 246.0, 250.0, 255.0, 325.0),
            1200 to listOf(205.0, 210.0, 212.0, 215.0, 218.0, 220.0, 222.0, 225.0, 232.0, 248.0, 282.0)
        ),
        minSamplesPerColumn = AthleteMmpBenchmarkQueries.MIN_WORKOUTS_FOR_DENSITY
    )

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
