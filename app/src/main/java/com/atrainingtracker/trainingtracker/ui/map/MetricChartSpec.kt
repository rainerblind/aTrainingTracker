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

package com.atrainingtracker.trainingtracker.ui.map

import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.LinearHistogramBin
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import java.util.EnumMap

private const val METERS_PER_KM = 1000.0
private const val POWER_HEADROOM_FACTOR = 1.1
private const val POWER_MIN_CEILING = 50.0
private const val CADENCE_HEADROOM_FACTOR = 1.15
private const val CADENCE_MIN_CEILING = 100.0
private const val SLOPE_MIN_SPAN = 2.0
private const val SLOPE_PAD_FRACTION = 0.1
private const val ALTITUDE_MIN_SPAN = 10.0
private const val ALTITUDE_PAD_FRACTION = 0.05
private const val W_PRIME_HEADROOM_FACTOR = 1.1
private const val W_PRIME_MIN_CEILING = 10.0
private const val HR_PADDING_BPM = 5.0
private const val HR_MIN_FLOOR_BPM = 30.0
private const val HR_MIN_CEILING_BPM = 100.0
private const val SPEED_HEADROOM_FACTOR = 1.1
private const val SPEED_MIN_CEILING = 5.0
private const val PACE_MIN_SCALE = 0.95
private const val PACE_MAX_SCALE = 1.05
private const val PACE_MAX_CAP = 20.0
private const val DFA_A1_MIN_BOUND = 0.2
private const val DFA_A1_MAX_BOUND = 1.4
private const val HRV_MAX_CLEAN_ARTIFACT_RATE = 5.0
private const val FALLBACK_NICE_TICK_ALPHA = 0.25f
private const val SLOPE_ZERO_REFERENCE_ALPHA = 0.5f
private const val TEMPERATURE_FREEZING_REFERENCE_ALPHA = 0.45f

/**
 * Strongly-typed configuration context consumed by [MetricChartSpec] implementations when
 * computing Y-axis domains, training/form bands, threshold guidelines, and histogram tints
 * (`REQ-UI-2821.1` / `ATT-10238`).
 */
internal data class MetricChartContext(
    val unit: MyUnits,
    val paceCeilingMinKm: Float,
    val hrThresholds: HeartRateZoneThresholds?,
    val powerThresholds: PowerZoneThresholds?,
    val dfaA1ThresholdT1: Float,
    val dfaA1ThresholdT2: Float,
    val isDarkSurface: Boolean,
    val hasCustomColorOverride: Boolean
)

/**
 * Horizontal reference guideline value and opacity drawn when no explicit threshold dashes apply.
 */
internal data class MetricReferenceLine(
    val value: Double,
    val alpha: Float
)

/**
 * Polymorphic per-metric specification replacing scattered `when (metricType)` switches across
 * [TelemetryMetricGraph] (`REQ-UI-2821.1` / `ATT-10238`).
 *
 * Preserves the Canonical Physiological Zone Palette Invariant (`ATT-10831`): physiological zones
 * (`HEART_RATE`, `POWER`, `HRV_DFA_A1`) route exclusively through [TelemetryZoneMath] canonical
 * `TTColor.Zone1..Zone6` tokens (with `Zone7StrokeDark` strictly for `Zone7` on Dark/AMOLED).
 */
internal sealed interface MetricChartSpec {
    val metricType: TelemetryMetricType
    val isInvertedYAxis: Boolean get() = false
    val isHrvMetric: Boolean get() = false
    val supportsIntermediateAxisLabels: Boolean get() = false
    val supportsUnzonedNiceTicks: Boolean get() = false
    val supportsFreshModelOverlay: Boolean get() = false

    fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double>

    fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = emptyList()

    fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = emptyList()

    fun recolorMarginalHistogramBins(
        rawBins: List<LinearHistogramBin>,
        context: MetricChartContext
    ): List<LinearHistogramBin> = rawBins

    fun computeFallbackReferenceLines(
        dataMin: Double,
        dataMax: Double,
        fallbackNiceTicks: List<Double>,
        context: MetricChartContext
    ): List<MetricReferenceLine> = emptyList()

    fun hasConfiguredZones(context: MetricChartContext): Boolean = false

    fun resolveFillBaselineValue(dataMin: Double, dataMax: Double): Double? = null
}

private fun minMaxOf(values: List<Double>): Pair<Double, Double> =
    (values.minOrNull() ?: 0.0) to (values.maxOrNull() ?: 1.0)

private fun recolorBinsByMidpoint(
    rawBins: List<LinearHistogramBin>,
    resolveColor: (Double) -> Color
): List<LinearHistogramBin> = rawBins.map { bin ->
    val mid = (bin.rangeMin + bin.rangeMax) / 2.0
    bin.copy(color = resolveColor(mid))
}

private object HeartRateChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.HEART_RATE
    override val supportsIntermediateAxisLabels = true
    override val supportsUnzonedNiceTicks = true
    override val supportsFreshModelOverlay = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> {
        val (min, max) = minMaxOf(effectiveValues)
        return (min - HR_PADDING_BPM).coerceAtLeast(HR_MIN_FLOOR_BPM) to
            (max + HR_PADDING_BPM).coerceAtLeast(HR_MIN_CEILING_BPM)
    }

    override fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = context.hrThresholds?.let {
        TelemetryZoneMath.calculateHeartRateZoneBands(it, dataMin, dataMax)
    } ?: emptyList()

    override fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = context.hrThresholds?.let {
        TelemetryZoneMath.calculateThresholdDashes(
            it.z1Max,
            it.z2Max,
            it.z3Max,
            it.z4Max,
            dataMin,
            dataMax
        )
    } ?: emptyList()

    override fun computeFallbackReferenceLines(
        dataMin: Double,
        dataMax: Double,
        fallbackNiceTicks: List<Double>,
        context: MetricChartContext
    ): List<MetricReferenceLine> = fallbackNiceTicks.map {
        MetricReferenceLine(value = it, alpha = FALLBACK_NICE_TICK_ALPHA)
    }

    override fun hasConfiguredZones(context: MetricChartContext): Boolean =
        context.hrThresholds != null
}

private object PowerChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.POWER
    override val supportsIntermediateAxisLabels = true
    override val supportsUnzonedNiceTicks = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> {
        val (_, max) = minMaxOf(effectiveValues)
        return 0.0 to (max * POWER_HEADROOM_FACTOR).coerceAtLeast(POWER_MIN_CEILING)
    }

    override fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = context.powerThresholds?.let {
        TelemetryZoneMath.calculatePowerZoneBands(it, dataMin, dataMax)
    } ?: emptyList()

    override fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = context.powerThresholds?.let {
        TelemetryZoneMath.calculatePowerThresholdDashes(it, dataMin, dataMax)
    } ?: emptyList()

    override fun computeFallbackReferenceLines(
        dataMin: Double,
        dataMax: Double,
        fallbackNiceTicks: List<Double>,
        context: MetricChartContext
    ): List<MetricReferenceLine> = fallbackNiceTicks.map {
        MetricReferenceLine(value = it, alpha = FALLBACK_NICE_TICK_ALPHA)
    }

    override fun hasConfiguredZones(context: MetricChartContext): Boolean =
        context.powerThresholds != null
}

private class ZeroFlooredHeadroomSpec(
    override val metricType: TelemetryMetricType,
    private val headroomFactor: Double,
    private val minCeiling: Double
) : MetricChartSpec {
    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> {
        val (_, max) = minMaxOf(effectiveValues)
        return 0.0 to (max * headroomFactor).coerceAtLeast(minCeiling)
    }
}

private object PaceChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.PACE
    override val isInvertedYAxis = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> {
        val (min, max) = minMaxOf(effectiveValues)
        val effectiveCeiling = if (context.unit == MyUnits.METRIC) {
            context.paceCeilingMinKm.toDouble()
        } else {
            context.paceCeilingMinKm.toDouble() * (BANALService.METER_PER_MILE / METERS_PER_KM)
        }
        val paceMin = (min * PACE_MIN_SCALE).coerceAtLeast(effectiveCeiling)
        val paceMax = (max * PACE_MAX_SCALE).coerceAtMost(PACE_MAX_CAP)
        return paceMin to paceMax.coerceAtLeast(paceMin + 1.0)
    }
}

private object SlopeChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.SLOPE

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> {
        val (min, max) = minMaxOf(effectiveValues)
        val span = (max - min).coerceAtLeast(SLOPE_MIN_SPAN)
        val pad = span * SLOPE_PAD_FRACTION
        val boundMin = if (min >= 0.0) 0.0 else (min - pad)
        val boundMax = if (max <= 0.0) 0.0 else (max + pad)
        return if (boundMax - boundMin < SLOPE_MIN_SPAN) {
            (boundMin - 1.0) to (boundMax + 1.0)
        } else {
            boundMin to boundMax
        }
    }

    override fun computeFallbackReferenceLines(
        dataMin: Double,
        dataMax: Double,
        fallbackNiceTicks: List<Double>,
        context: MetricChartContext
    ): List<MetricReferenceLine> = if (dataMin < 0.0 && dataMax > 0.0) {
        listOf(MetricReferenceLine(value = 0.0, alpha = SLOPE_ZERO_REFERENCE_ALPHA))
    } else {
        emptyList()
    }

    override fun resolveFillBaselineValue(dataMin: Double, dataMax: Double): Double? =
        if (0.0 in dataMin..dataMax) 0.0 else null
}

private object AltitudeChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.ALTITUDE

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> {
        val (min, max) = minMaxOf(effectiveValues)
        val span = (max - min).coerceAtLeast(ALTITUDE_MIN_SPAN)
        val pad = span * ALTITUDE_PAD_FRACTION
        return (min - pad) to (max + pad)
    }
}

private object HrvDfaA1ChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.HRV_DFA_A1
    override val isInvertedYAxis = true
    override val isHrvMetric = true
    override val supportsIntermediateAxisLabels = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> = DFA_A1_MIN_BOUND to DFA_A1_MAX_BOUND

    override fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = TelemetryZoneMath.calculateHrvDfaA1ZoneBands(
        t1 = context.dfaA1ThresholdT1,
        t2 = context.dfaA1ThresholdT2,
        dataMin = dataMin,
        dataMax = dataMax
    )

    override fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = TelemetryZoneMath.calculateHrvDfaA1ThresholdDashes(
        t1 = context.dfaA1ThresholdT1,
        t2 = context.dfaA1ThresholdT2,
        dataMin = dataMin,
        dataMax = dataMax
    )

    override fun recolorMarginalHistogramBins(
        rawBins: List<LinearHistogramBin>,
        context: MetricChartContext
    ): List<LinearHistogramBin> = recolorBinsByMidpoint(rawBins) { mid ->
        TelemetryZoneMath.resolveHrvDfaA1ZoneColor(
            alpha1 = mid,
            t1 = context.dfaA1ThresholdT1,
            t2 = context.dfaA1ThresholdT2
        )
    }
}

private object HrvRmssdChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.HRV_RMSSD
    override val isHrvMetric = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> {
        val cleanPrimary = pathPoints.indices.mapNotNull { idx ->
            val v = rawValues.getOrNull(idx)
            val rate = pathPoints[idx].hrvArtifactRate
            if (v != null && (rate == null || rate <= HRV_MAX_CLEAN_ARTIFACT_RATE)) v else null
        }
        val overlayValues = activeOverlaySeries.flatMap { series ->
            series.points.mapNotNull { pt ->
                resolveOverlayValueForChart(
                    rawValue = pt.value,
                    metricType = metricType,
                    unit = context.unit,
                    paceCeilingMinKm = context.paceCeilingMinKm
                )
            }
        }
        return TelemetryZoneMath.calculateHrvRmssdYAxisBounds(
            cleanPrimary.ifEmpty { validValues } + overlayValues
        )
    }
}

private object VerticalOscillationChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.VERTICAL_OSCILLATION
    override val supportsIntermediateAxisLabels = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> =
        RunningDynamicsChartMath.calculateVerticalOscillationYAxisBounds(effectiveValues, context.unit)

    override fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = RunningDynamicsChartMath.calculateVerticalOscillationFormBands(
        unit = context.unit,
        dataMin = dataMin,
        dataMax = dataMax,
        isDarkTheme = context.isDarkSurface
    )

    override fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = RunningDynamicsChartMath.calculateVerticalOscillationThresholdDashes(
        unit = context.unit,
        dataMin = dataMin,
        dataMax = dataMax
    )

    override fun recolorMarginalHistogramBins(
        rawBins: List<LinearHistogramBin>,
        context: MetricChartContext
    ): List<LinearHistogramBin> = if (context.hasCustomColorOverride) {
        rawBins
    } else {
        recolorBinsByMidpoint(rawBins) { mid ->
            RunningDynamicsChartMath.resolveVerticalOscillationFormColor(
                displayValue = mid,
                unit = context.unit,
                isDarkTheme = context.isDarkSurface
            )
        }
    }
}

private object GroundContactTimeChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.GROUND_CONTACT_TIME
    override val supportsIntermediateAxisLabels = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> =
        RunningDynamicsChartMath.calculateGroundContactTimeYAxisBounds(effectiveValues)

    override fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = RunningDynamicsChartMath.calculateGroundContactTimeFormBands(
        dataMin = dataMin,
        dataMax = dataMax,
        isDarkTheme = context.isDarkSurface
    )

    override fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = RunningDynamicsChartMath.calculateGroundContactTimeThresholdDashes(
        dataMin = dataMin,
        dataMax = dataMax
    )

    override fun recolorMarginalHistogramBins(
        rawBins: List<LinearHistogramBin>,
        context: MetricChartContext
    ): List<LinearHistogramBin> = if (context.hasCustomColorOverride) {
        rawBins
    } else {
        recolorBinsByMidpoint(rawBins) { mid ->
            RunningDynamicsChartMath.resolveGroundContactTimeFormColor(
                gctMs = mid,
                isDarkTheme = context.isDarkSurface
            )
        }
    }
}

private object StepLengthChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.STEP_LENGTH

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> =
        RunningDynamicsChartMath.calculateStepLengthYAxisBounds(effectiveValues, context.unit)
}

private object VerticalRatioChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.VERTICAL_RATIO
    override val supportsIntermediateAxisLabels = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> =
        RunningDynamicsChartMath.calculateVerticalRatioYAxisBounds(effectiveValues)

    override fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = RunningDynamicsChartMath.calculateVerticalRatioFormBands(
        dataMin = dataMin,
        dataMax = dataMax,
        isDarkTheme = context.isDarkSurface
    )

    override fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = RunningDynamicsChartMath.calculateVerticalRatioThresholdDashes(
        dataMin = dataMin,
        dataMax = dataMax
    )

    override fun recolorMarginalHistogramBins(
        rawBins: List<LinearHistogramBin>,
        context: MetricChartContext
    ): List<LinearHistogramBin> = if (context.hasCustomColorOverride) {
        rawBins
    } else {
        recolorBinsByMidpoint(rawBins) { mid ->
            RunningDynamicsChartMath.resolveVerticalRatioFormColor(
                ratioPct = mid,
                isDarkTheme = context.isDarkSurface
            )
        }
    }
}

private object GroundContactBalanceChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE
    override val supportsIntermediateAxisLabels = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> =
        RunningDynamicsChartMath.calculateGroundContactBalanceYAxisBounds(effectiveValues)

    override fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = RunningDynamicsChartMath.calculateGroundContactBalanceSymmetryBands(
        dataMin = dataMin,
        dataMax = dataMax,
        isDarkTheme = context.isDarkSurface
    )

    override fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = RunningDynamicsChartMath.calculateGroundContactBalanceThresholdDashes(
        dataMin = dataMin,
        dataMax = dataMax
    )
}

private object PedalPowerBalanceChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.PEDAL_POWER_BALANCE
    override val supportsIntermediateAxisLabels = true

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> = PedalPowerBalanceChartMath.calculateYAxisBounds(effectiveValues)

    override fun computeZoneBands(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<TelemetryZoneBand> = PedalPowerBalanceChartMath.calculateSymmetryBands(
        dataMin = dataMin,
        dataMax = dataMax,
        isDarkTheme = context.isDarkSurface
    )

    override fun computeThresholdDashes(
        dataMin: Double,
        dataMax: Double,
        context: MetricChartContext
    ): List<Double> = PedalPowerBalanceChartMath.calculateThresholdDashes(
        dataMin = dataMin,
        dataMax = dataMax
    )
}

private object TemperatureChartSpec : MetricChartSpec {
    override val metricType = TelemetryMetricType.TEMPERATURE

    override fun computeYAxisBounds(
        effectiveValues: List<Double>,
        pathPoints: List<PathPoint>,
        rawValues: List<Double?>,
        validValues: List<Double>,
        activeOverlaySeries: List<TelemetrySourceSeries>,
        context: MetricChartContext
    ): Pair<Double, Double> =
        RunningDynamicsChartMath.calculateTemperatureYAxisBounds(effectiveValues, context.unit)

    override fun computeFallbackReferenceLines(
        dataMin: Double,
        dataMax: Double,
        fallbackNiceTicks: List<Double>,
        context: MetricChartContext
    ): List<MetricReferenceLine> {
        val freezing = RunningDynamicsChartMath.freezingPointInDisplayUnit(context.unit)
        return if (freezing > dataMin && freezing < dataMax) {
            listOf(MetricReferenceLine(value = freezing, alpha = TEMPERATURE_FREEZING_REFERENCE_ALPHA))
        } else {
            emptyList()
        }
    }
}

/**
 * Exhaustive lookup registry binding every [TelemetryMetricType] to its [MetricChartSpec]
 * (`REQ-UI-2821.1` / `ATT-10238`).
 */
internal object MetricChartSpecRegistry {

    private val registry: Map<TelemetryMetricType, MetricChartSpec> =
        EnumMap<TelemetryMetricType, MetricChartSpec>(TelemetryMetricType::class.java).apply {
            val allSpecs = listOf(
                HeartRateChartSpec,
                ZeroFlooredHeadroomSpec(
                    metricType = TelemetryMetricType.SPEED,
                    headroomFactor = SPEED_HEADROOM_FACTOR,
                    minCeiling = SPEED_MIN_CEILING
                ),
                PaceChartSpec,
                PowerChartSpec,
                PedalPowerBalanceChartSpec,
                ZeroFlooredHeadroomSpec(
                    metricType = TelemetryMetricType.CADENCE,
                    headroomFactor = CADENCE_HEADROOM_FACTOR,
                    minCeiling = CADENCE_MIN_CEILING
                ),
                SlopeChartSpec,
                AltitudeChartSpec,
                ZeroFlooredHeadroomSpec(
                    metricType = TelemetryMetricType.W_PRIME_BAL,
                    headroomFactor = W_PRIME_HEADROOM_FACTOR,
                    minCeiling = W_PRIME_MIN_CEILING
                ),
                HrvDfaA1ChartSpec,
                HrvRmssdChartSpec,
                VerticalOscillationChartSpec,
                GroundContactTimeChartSpec,
                StepLengthChartSpec,
                VerticalRatioChartSpec,
                GroundContactBalanceChartSpec,
                TemperatureChartSpec
            )
            for (spec in allSpecs) {
                put(spec.metricType, spec)
            }
        }

    fun specFor(metricType: TelemetryMetricType): MetricChartSpec =
        registry[metricType] ?: error("Missing MetricChartSpec registration for $metricType")

    fun allSpecs(): Collection<MetricChartSpec> = registry.values
}
