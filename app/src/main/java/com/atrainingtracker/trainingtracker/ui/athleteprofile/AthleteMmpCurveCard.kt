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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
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
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.MmpCurveChartMath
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
    private const val DURATION_BOUNDS_EPSILON = 1e-6
    private const val ANCHOR_SNAP_LOWER_T = 0.03
    private const val ANCHOR_SNAP_UPPER_T = 0.97

    /**
     * Evaluates the 2-parameter Critical Power hyperbola `P(t) = CP + (W'_kJ * 1000) / t` in Watts,
     * returning `null` when any input is non-finite or non-positive (`REQ-SET-138.3`).
     */
    fun computeCpHyperbolaWatts(
        durationSeconds: Double,
        cpWatts: Double,
        wPrimeKj: Double
    ): Double? {
        val valid = durationSeconds.isFinite() && durationSeconds > 0.0 &&
            cpWatts.isFinite() && cpWatts > 0.0 &&
            wPrimeKj.isFinite() && wPrimeKj > 0.0
        return if (valid) {
            (cpWatts + (wPrimeKj * JOULES_PER_KILOJOULE) / durationSeconds)
                .takeIf { it.isFinite() && it > 0.0 }
        } else {
            null
        }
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
        val cp = cpWatts?.takeIf { enableCriticalPowerModel && it.isFinite() && it > 0.0 }
        val wPrime = wPrimeKj?.takeIf { enableCriticalPowerModel && it.isFinite() && it > 0.0 }
        if (cp == null || wPrime == null) return emptyList()

        val steps = sampleCount.coerceAtLeast(2)
        return buildList(steps) {
            for (i in 0 until steps) {
                val frac = i.toFloat() / (steps - 1).toFloat()
                val durationSec = MmpCurveChartMath.logFractionToDuration(
                    fraction = frac,
                    minSec = bounds.minDurationSec,
                    maxSec = bounds.maxDurationSec
                )
                computeCpHyperbolaWatts(durationSec, cp, wPrime)?.let { add(frac to it) }
            }
        }
    }

    /**
     * Computes power-to-weight (`W/kg`) when both [watts] and [athleteWeightKg] are strictly finite and positive.
     */
    fun computeBenchmarkWPerKg(watts: Double, athleteWeightKg: Double?): Double? {
        val validWeight = athleteWeightKg?.takeIf { it.isFinite() && it > 0.0 }
        return if (watts.isFinite() && watts > 0.0 && validWeight != null) {
            (watts / validWeight).takeIf { it.isFinite() && it > 0.0 }
        } else {
            null
        }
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
     */
    @Suppress("CyclomaticComplexMethod")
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
        val gridReadout = activeGrid
            ?.takeIf {
                durationSec >= it.minDurationSec.toDouble() - DURATION_BOUNDS_EPSILON &&
                    durationSec <= it.maxDurationSec.toDouble() + DURATION_BOUNDS_EPSILON
            }
            ?.lookupAtDuration(durationSec)

        val resolvedPair = when {
            sortedBenchmarks.isNotEmpty() -> interpolateBenchmarksInLogSpace(sortedBenchmarks, durationSec)
            activeGrid != null -> {
                val fallback = gridReadout ?: activeGrid.lookupAtDuration(durationSec)
                fallback?.let { it.durationSeconds to it.maxWatts }
            }
            else -> null
        }

        return resolvedPair
            ?.takeIf { (_, maxW) -> maxW.isFinite() && maxW > 0.0 }
            ?.let { (resolvedDurSec, resolvedMaxW) ->
            val resolvedMedianW = if (includeMedian) {
                gridReadout?.medianWatts?.takeIf { it.isFinite() && it > 0.0 }
            } else {
                null
            }
            val sampleCount = if (includeMedian) (gridReadout?.sampleCount ?: 0) else 0
            AthleteMmpScrubReadout(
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
    }

    private fun interpolateBenchmarksInLogSpace(
        sortedBenchmarks: List<AthleteMmpBenchmark>,
        durationSec: Double
    ): Pair<Int, Double> {
        val first = sortedBenchmarks.first()
        val last = sortedBenchmarks.last()
        return when {
            sortedBenchmarks.size == 1 || durationSec <= first.durationSeconds.toDouble() ->
                first.durationSeconds to first.peakWatts
            durationSec >= last.durationSeconds.toDouble() ->
                last.durationSeconds to last.peakWatts
            else -> {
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
                    t <= ANCHOR_SNAP_LOWER_T -> 0.0
                    t >= ANCHOR_SNAP_UPPER_T -> 1.0
                    else -> t
                }
                val snappedDur = when {
                    t <= ANCHOR_SNAP_LOWER_T -> bLo.durationSeconds
                    t >= ANCHOR_SNAP_UPPER_T -> bHi.durationSeconds
                    else -> AthleteMetricsPlotMath.safeRoundToIntOrNull(durationSec)
                        ?.coerceIn(bLo.durationSeconds, bHi.durationSeconds) ?: bLo.durationSeconds
                }
                val interpWatts = bLo.peakWatts + effectiveT * (bHi.peakWatts - bLo.peakWatts)
                snappedDur to interpWatts
            }
        }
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
private const val MMP_DARK_LUMINANCE_THRESHOLD = 0.5f
private const val MMP_LEGEND_DASH_ON = 6f
private const val MMP_LEGEND_DASH_OFF = 5f

@Suppress("LongMethod", "CyclomaticComplexMethod")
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
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < MMP_DARK_LUMINANCE_THRESHOLD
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
            val dashEffect = remember {
                PathEffect.dashPathEffect(floatArrayOf(MMP_LEGEND_DASH_ON, MMP_LEGEND_DASH_OFF), 0f)
            }
            Canvas(modifier = Modifier.size(width = 14.dp, height = 4.dp)) {
                drawLine(
                    color = color,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = dashEffect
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
@Suppress("LongMethod")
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

@Suppress("LongMethod")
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

// AthleteMmpCurveCanvas & gesture handler reside in sibling AthleteMmpCurveCanvas.kt (REQ-UI-2826.1/.2).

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

@Preview(showBackground = true, name = "Athlete MMP Card - Empty Light", widthDp = 380)
@Composable
private fun AthleteMmpCurveCardEmptyLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            AthleteMmpCurveCard(
                selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                selectedBenchmarks = emptyList(),
                allTimeBenchmarks = emptyList(),
                athleteWeightKg = null,
                enableCriticalPowerModel = false,
                cpWatts = null,
                wPrimeKj = null,
                onSelectWindow = {},
                onBenchmarkClick = {},
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Athlete MMP Card - Empty Dark AMOLED", widthDp = 380)
@Composable
private fun AthleteMmpCurveCardEmptyDarkAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            AthleteMmpCurveCard(
                selectedWindow = MmpTimeWindow.ALL_TIME,
                selectedBenchmarks = emptyList(),
                allTimeBenchmarks = emptyList(),
                athleteWeightKg = null,
                enableCriticalPowerModel = false,
                cpWatts = null,
                wPrimeKj = null,
                onSelectWindow = {},
                onBenchmarkClick = {},
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Suppress("MagicNumber")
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

@Suppress("MagicNumber")
private fun previewRecentMmpBenchmarks(): List<AthleteMmpBenchmark> = listOf(
    AthleteMmpBenchmark(5, 710.0, 101L, "Evening Sprint Ride", 1_789_000_000_000L),
    AthleteMmpBenchmark(60, 425.0, 102L, "Hill Repeats", 1_789_500_000_000L),
    AthleteMmpBenchmark(300, 325.0, 103L, "VO2max Intervals", 1_790_000_000_000L),
    AthleteMmpBenchmark(1200, 282.0, 104L, "20m FTP Test", 1_790_500_000_000L)
)

@Suppress("MagicNumber")
private fun previewAllTimeMmpBenchmarks(): List<AthleteMmpBenchmark> = listOf(
    AthleteMmpBenchmark(5, 780.0, 51L, "Summer Criterium", 1_775_000_000_000L),
    AthleteMmpBenchmark(60, 460.0, 52L, "KOM Attempt", 1_778_000_000_000L),
    AthleteMmpBenchmark(300, 345.0, 53L, "Alpine Climb", 1_780_000_000_000L),
    AthleteMmpBenchmark(1200, 295.0, 54L, "Season Peak TT", 1_782_000_000_000L)
)
