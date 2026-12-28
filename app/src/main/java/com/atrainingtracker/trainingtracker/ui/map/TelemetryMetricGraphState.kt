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

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.physiology.PowerHrDynamicsCalculator
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TelemetryGraphColorPreferences
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.TelemetryHistogramCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val AXIS_TEXT_SIZE_PX = 28f
private const val ZONE_LABEL_TEXT_SIZE_PX = 24f
private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5
private const val ZONE_FILL_TOP_ALPHA = 0.22f
private const val ZONE_FILL_BOTTOM_ALPHA = 0.04f
private const val MARGINAL_HISTOGRAM_BINS = 20

internal data class TelemetryGraphColorState(
    val accentColor: Color,
    val hasCustomColorOverride: Boolean
)

internal data class TelemetryOverlaySelectionState(
    val hasMultiSourceOverlays: Boolean,
    val effectiveSingleSourceName: String?,
    val effectiveEnabledOverlayIds: Set<String>,
    val activeOverlaySeries: List<TelemetrySourceSeries>,
    val onToggleOverlay: (String) -> Unit
)

internal data class TelemetryChartAssemblyInput(
    val pathPoints: List<PathPoint>,
    val metricType: TelemetryMetricType,
    val xAxisDomain: ProfileXAxisDomain,
    val bSportType: BSportType,
    val zoomScale: Float,
    val startDist: Double,
    val hrZoneThresholds: HeartRateZoneThresholds?,
    val powerZoneThresholds: PowerZoneThresholds?,
    val paceCeilingMinKm: Float,
    val zoneDistribution: ZoneDistributionData?,
    val zoneDisplayMode: ZoneCardDisplayMode,
    val cardioPowerDynamics: CardioPowerDynamicsRecord?,
    val enableCardioPowerDynamics: Boolean,
    val effectiveShowFreshModel: Boolean,
    val dfaA1ThresholdT1: Float,
    val dfaA1ThresholdT2: Float,
    val overlaySeries: List<TelemetrySourceSeries>,
    val activeOverlaySeries: List<TelemetrySourceSeries>
)

@Composable
internal fun rememberTelemetryOverlaySelectionState(
    metricType: TelemetryMetricType,
    overlaySeries: List<TelemetrySourceSeries>,
    enabledOverlayIds: Set<String>,
    onToggleOverlay: ((String) -> Unit)?
): TelemetryOverlaySelectionState {
    var localEnabledOverlayIds by rememberSaveable(
        metricType,
        overlaySeries.map { it.columnName },
        enabledOverlayIds
    ) { mutableStateOf(enabledOverlayIds) }
    val effectiveEnabledOverlayIds = if (onToggleOverlay != null) enabledOverlayIds else localEnabledOverlayIds
    val handleToggleOverlay: (String) -> Unit = onToggleOverlay ?: { colName ->
        localEnabledOverlayIds = if (colName in localEnabledOverlayIds) {
            localEnabledOverlayIds - colName
        } else {
            localEnabledOverlayIds + colName
        }
    }
    val hasMultiSourceOverlays = overlaySeries.size >= 2
    val localSingleSourceNames = LocalSingleSourceNames.current
    val effectiveSingleSourceName = remember(metricType, localSingleSourceNames, overlaySeries) {
        resolveSingleSourceNameForMetric(metricType, localSingleSourceNames, overlaySeries)
    }
    val activeOverlaySeries = remember(overlaySeries, effectiveEnabledOverlayIds, hasMultiSourceOverlays) {
        if (hasMultiSourceOverlays) {
            overlaySeries.filter { it.columnName in effectiveEnabledOverlayIds }
        } else {
            emptyList()
        }
    }
    return TelemetryOverlaySelectionState(
        hasMultiSourceOverlays = hasMultiSourceOverlays,
        effectiveSingleSourceName = effectiveSingleSourceName,
        effectiveEnabledOverlayIds = effectiveEnabledOverlayIds,
        activeOverlaySeries = activeOverlaySeries,
        onToggleOverlay = handleToggleOverlay
    )
}

@Composable
internal fun rememberTelemetryChartDrawConfig(
    input: TelemetryChartAssemblyInput
): TelemetryChartDrawConfig? {
    val spec = remember(input.metricType) { MetricChartSpecRegistry.specFor(input.metricType) }
    val baseContext = rememberMetricChartContext(input)
    val colorState = rememberTelemetryGraphColorState(input.metricType)
    val context = remember(baseContext, colorState.hasCustomColorOverride) {
        baseContext.copy(hasCustomColorOverride = colorState.hasCustomColorOverride)
    }
    val domainState = rememberTelemetryChartDomainState(spec, input, context) ?: return null
    val stylingState = rememberTelemetryChartStylingState(
        spec = spec,
        context = context,
        pathPoints = input.pathPoints,
        domain = domainState,
        accentColor = colorState.accentColor,
        zoneDistribution = input.zoneDistribution
    )
    val viewportConfig = rememberTelemetryChartViewportConfig(input)
    val paints = rememberTelemetryChartDrawPaints(context.unit)
    val colorScheme = MaterialTheme.colorScheme
    val curveCacheBuildListener = LocalTelemetryCurveCacheBuildListener.current

    return remember(
        spec,
        context,
        domainState,
        stylingState,
        viewportConfig,
        paints,
        colorScheme,
        curveCacheBuildListener
    ) {
        TelemetryChartDrawConfig(
            spec = spec,
            context = context,
            domain = domainState,
            styling = stylingState,
            viewport = viewportConfig,
            paints = paints,
            colorScheme = colorScheme,
            curveCacheBuildListener = curveCacheBuildListener
        )
    }
}

@Composable
private fun rememberTelemetryChartViewportConfig(
    input: TelemetryChartAssemblyInput
): TelemetryChartViewportConfig {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val currentLocale = remember(configuration) {
        configuration.locales.let { if (it.isEmpty) Locale.getDefault() else it[0] }
    }
    return remember(
        input.startDist,
        input.zoomScale,
        isLandscape,
        currentLocale,
        input.zoneDistribution,
        input.zoneDisplayMode,
        input.effectiveShowFreshModel,
        input.activeOverlaySeries,
        input.overlaySeries
    ) {
        TelemetryChartViewportConfig(
            startDist = input.startDist,
            zoomScale = input.zoomScale,
            isLandscape = isLandscape,
            currentLocale = currentLocale,
            zoneDistribution = input.zoneDistribution,
            zoneDisplayMode = input.zoneDisplayMode,
            effectiveShowFreshModel = input.effectiveShowFreshModel,
            activeOverlaySeries = input.activeOverlaySeries,
            overlaySeries = input.overlaySeries
        )
    }
}

@Composable
private fun rememberMetricChartContext(input: TelemetryChartAssemblyInput): MetricChartContext {
    val context = LocalContext.current
    val effectiveHrThresholds = remember(input.hrZoneThresholds, input.bSportType, context) {
        val resolved = input.hrZoneThresholds ?: TelemetryZoneMath.loadHeartRateThresholds(context, input.bSportType)
        resolved?.takeIf { TelemetryZoneMath.isValidHeartRateThresholds(it) }
    }
    val effectivePowerThresholds = remember(input.powerZoneThresholds, context) {
        val resolved = input.powerZoneThresholds ?: TelemetryZoneMath.loadPowerThresholds(context)
        resolved?.takeIf { TelemetryZoneMath.isValidPowerThresholds(it) }
    }
    val unit = remember {
        runCatching { TrainingApplication.getUnit() }.getOrDefault(MyUnits.METRIC)
    }
    val colorScheme = MaterialTheme.colorScheme
    val isDarkSurface = remember(colorScheme) {
        TTColor.relativeLuminance(colorScheme.surface) < DARK_SURFACE_LUMINANCE_THRESHOLD
    }
    return remember(
        input.metricType,
        unit,
        input.paceCeilingMinKm,
        effectiveHrThresholds,
        effectivePowerThresholds,
        input.dfaA1ThresholdT1,
        input.dfaA1ThresholdT2,
        isDarkSurface
    ) {
        MetricChartContext(
            unit = unit,
            paceCeilingMinKm = input.paceCeilingMinKm,
            hrThresholds = effectiveHrThresholds,
            powerThresholds = effectivePowerThresholds,
            dfaA1ThresholdT1 = input.dfaA1ThresholdT1,
            dfaA1ThresholdT2 = input.dfaA1ThresholdT2,
            isDarkSurface = isDarkSurface,
            hasCustomColorOverride = false
        )
    }
}

@Composable
private fun rememberTelemetryGraphColorState(metricType: TelemetryMetricType): TelemetryGraphColorState {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val graphColorPrefs = remember(context) {
        TelemetryGraphColorPreferences.resolveSharedPreferences(context)
    }
    var graphColorRevision by remember { mutableIntStateOf(0) }
    val metricColorPrefKey = remember(metricType) {
        TelemetryGraphColorPreferences.preferenceKey(metricType)
    }
    DisposableEffect(graphColorPrefs, metricColorPrefKey) {
        if (graphColorPrefs == null) {
            onDispose {}
        } else {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
                val matchesKey = changedKey == null ||
                    changedKey == metricColorPrefKey ||
                    changedKey.startsWith(TelemetryGraphColorPreferences.KEY_PREFIX)
                if (matchesKey) graphColorRevision++
            }
            graphColorPrefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { graphColorPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
    }
    val accentColor = remember(metricType, colorScheme, graphColorPrefs, graphColorRevision) {
        TelemetryGraphColorPreferences.resolveAccentColor(graphColorPrefs, metricType, colorScheme)
    }
    val hasOverride = remember(metricType, graphColorPrefs, graphColorRevision) {
        TelemetryGraphColorPreferences.hasCustomColorOverride(graphColorPrefs, metricType)
    }
    return remember(accentColor, hasOverride) { TelemetryGraphColorState(accentColor, hasOverride) }
}

@Composable
private fun rememberTelemetryChartDomainState(
    spec: MetricChartSpec,
    input: TelemetryChartAssemblyInput,
    context: MetricChartContext
): TelemetryChartDomainState? {
    val hasPowerChannelForBalance = remember(input.pathPoints, spec.metricType) {
        spec.metricType == TelemetryMetricType.PEDAL_POWER_BALANCE && input.pathPoints.any { it.power != null }
    }
    val rawValues = remember(
        input.pathPoints, spec.metricType, context.unit, context.paceCeilingMinKm, hasPowerChannelForBalance
    ) {
        input.pathPoints.map { pt ->
            if (spec.metricType == TelemetryMetricType.PEDAL_POWER_BALANCE) {
                pt.pedalPowerBalancePct?.takeIf {
                    com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
                        .isValidActiveBalanceSample(it, pt.power?.toDouble(), hasPowerChannelForBalance)
                }
            } else {
                TelemetryMetricUtils.extractMetricValue(pt, spec.metricType, context.unit, context.paceCeilingMinKm)
            }
        }
    }
    val validValues = remember(rawValues) { rawValues.filterNotNull() }
    if (validValues.isEmpty()) return null

    val hasPowerData = remember(input.pathPoints) { input.pathPoints.any { it.power != null && it.power > 0 } }
    val canRenderFresh = spec.supportsFreshModelOverlay &&
        input.cardioPowerDynamics != null &&
        input.enableCardioPowerDynamics &&
        hasPowerData
    val freshHrTrajectory = remember(input.pathPoints, input.cardioPowerDynamics, canRenderFresh) {
        simulateFreshHrTrajectoryIfEnabled(input.pathPoints, input.cardioPowerDynamics, canRenderFresh)
    }
    val spanMetrics = rememberTelemetrySpanMetrics(input.pathPoints, input.xAxisDomain, input.zoomScale)
    val workoutAverage = remember(input.pathPoints, spec.metricType, context.unit) {
        TelemetryMetricUtils.computeWorkoutAverage(input.pathPoints, spec.metricType, context.unit)
    }
    val (dataMin, dataMax) = remember(
        spec, input.pathPoints, rawValues, validValues, context,
        canRenderFresh, input.effectiveShowFreshModel, freshHrTrajectory, input.activeOverlaySeries
    ) {
        val activeFresh = if (canRenderFresh && input.effectiveShowFreshModel) freshHrTrajectory else emptyList()
        computeEffectiveYAxisBounds(spec, input, rawValues, validValues, context, activeFresh)
    }
    val visibleAverageValue = remember(workoutAverage, dataMin, dataMax) {
        resolveVisibleAverageValue(workoutAverage, dataMin, dataMax)
    }
    return remember(
        spanMetrics, rawValues, dataMin, dataMax, visibleAverageValue,
        canRenderFresh, freshHrTrajectory, hasPowerChannelForBalance
    ) {
        TelemetryChartDomainState(
            isTrackless = spanMetrics.isTrackless, isTimeDomain = spanMetrics.isTimeDomain,
            totalSpan = spanMetrics.totalSpan, visibleSpan = spanMetrics.visibleSpan,
            rawValues = rawValues, dataMin = dataMin, dataMax = dataMax,
            visibleAverageValue = visibleAverageValue,
            canRenderFreshModelOverlay = canRenderFresh, freshHrTrajectory = freshHrTrajectory,
            hasPowerChannelForBalance = hasPowerChannelForBalance
        )
    }
}

private data class TelemetrySpanMetrics(
    val isTrackless: Boolean,
    val isTimeDomain: Boolean,
    val totalSpan: Double,
    val visibleSpan: Double
)

@Composable
private fun rememberTelemetrySpanMetrics(
    pathPoints: List<PathPoint>,
    xAxisDomain: ProfileXAxisDomain,
    zoomScale: Float
): TelemetrySpanMetrics {
    val isTrackless = remember(pathPoints) { ProfileDomainMath.isTracklessWorkout(pathPoints) }
    val isTimeDomain = remember(xAxisDomain, pathPoints) {
        ProfileDomainMath.isEffectiveTimeDomain(xAxisDomain, pathPoints)
    }
    val totalSpan = remember(xAxisDomain, pathPoints) {
        ProfileDomainMath.calculateTotalSpan(xAxisDomain, pathPoints)
    }
    val visibleSpan = remember(totalSpan, zoomScale) {
        ElevationProfileZoomMath.calculateVisibleDistance(totalSpan, zoomScale)
    }
    return remember(isTrackless, isTimeDomain, totalSpan, visibleSpan) {
        TelemetrySpanMetrics(isTrackless, isTimeDomain, totalSpan, visibleSpan)
    }
}

private fun simulateFreshHrTrajectoryIfEnabled(
    pathPoints: List<PathPoint>,
    cardioPowerDynamics: CardioPowerDynamicsRecord?,
    canRenderFresh: Boolean
): List<Double?> = if (canRenderFresh && cardioPowerDynamics != null) {
    PowerHrDynamicsCalculator.simulateTrajectory(
        powerSamples = pathPoints.map { it.power?.toDouble() },
        timestampsSec = pathPoints.map { it.timeSec },
        tau = cardioPowerDynamics.tauStart,
        hr0 = cardioPowerDynamics.hr0Start,
        k = cardioPowerDynamics.kStart
    )
} else {
    emptyList()
}

private fun computeEffectiveYAxisBounds(
    spec: MetricChartSpec,
    input: TelemetryChartAssemblyInput,
    rawValues: List<Double?>,
    validValues: List<Double>,
    context: MetricChartContext,
    activeFreshTrajectory: List<Double?>
): Pair<Double, Double> {
    val baseValues = if (activeFreshTrajectory.isNotEmpty()) {
        validValues + activeFreshTrajectory.filterNotNull()
    } else {
        validValues
    }
    val effectiveValues = if (input.activeOverlaySeries.isNotEmpty()) {
        baseValues + input.activeOverlaySeries.flatMap { series ->
            series.points.mapNotNull { pt ->
                resolveOverlayValueForChart(pt.value, spec.metricType, context.unit, context.paceCeilingMinKm)
            }
        }
    } else {
        baseValues
    }
    return spec.computeYAxisBounds(
        effectiveValues = effectiveValues,
        pathPoints = input.pathPoints,
        rawValues = rawValues,
        validValues = validValues,
        activeOverlaySeries = input.activeOverlaySeries,
        context = context
    )
}

@Composable
private fun rememberTelemetryChartStylingState(
    spec: MetricChartSpec,
    context: MetricChartContext,
    pathPoints: List<PathPoint>,
    domain: TelemetryChartDomainState,
    accentColor: Color,
    zoneDistribution: ZoneDistributionData?
): TelemetryChartStylingState {
    val zoneBands = remember(spec, context, domain.dataMin, domain.dataMax) {
        spec.computeZoneBands(domain.dataMin, domain.dataMax, context)
    }
    val zoneStrokeStops = remember(spec, zoneBands, context, domain.dataMin, domain.dataMax) {
        buildZoneGradientStopsForContext(spec, zoneBands, context, domain.dataMin, domain.dataMax, 1f, 1f)
    }
    val zoneFillStops = remember(spec, zoneBands, context, domain.dataMin, domain.dataMax) {
        buildZoneGradientStopsForContext(
            spec,
            zoneBands,
            context,
            domain.dataMin,
            domain.dataMax,
            ZONE_FILL_TOP_ALPHA,
            ZONE_FILL_BOTTOM_ALPHA
        )
    }
    val thresholdDashes = remember(spec, context, domain.dataMin, domain.dataMax) {
        spec.computeThresholdDashes(domain.dataMin, domain.dataMax, context)
    }
    val nonZonedHistogram = remember(
        spec, context, pathPoints, domain.rawValues, domain.dataMin, domain.dataMax, accentColor, zoneDistribution
    ) {
        if (zoneDistribution != null || domain.dataMax <= domain.dataMin) {
            emptyList()
        } else {
            val rawBins = TelemetryHistogramCalculator.computeLinearMarginalHistogram(
                values = domain.rawValues,
                timestamps = pathPoints.map { it.timeSec },
                dataMin = domain.dataMin,
                dataMax = domain.dataMax,
                numBins = MARGINAL_HISTOGRAM_BINS,
                color = accentColor
            )
            spec.recolorMarginalHistogramBins(rawBins, context)
        }
    }
    return remember(accentColor, zoneBands, zoneStrokeStops, zoneFillStops, thresholdDashes, nonZonedHistogram) {
        TelemetryChartStylingState(
            accentColor = accentColor,
            useZoneColoredCurve = zoneStrokeStops.size >= 2 && zoneFillStops.size >= 2,
            zoneBands = zoneBands,
            zoneStrokeStops = zoneStrokeStops,
            zoneFillStops = zoneFillStops,
            thresholdDashes = thresholdDashes,
            nonZonedHistogram = nonZonedHistogram
        )
    }
}

private fun buildZoneGradientStopsForContext(
    spec: MetricChartSpec,
    zoneBands: List<TelemetryZoneBand>,
    context: MetricChartContext,
    dataMin: Double,
    dataMax: Double,
    topAlpha: Float,
    bottomAlpha: Float
): List<Pair<Float, Color>> = TelemetryZoneMath.buildMetricZoneGradientStops(
    metricType = spec.metricType,
    zoneBands = zoneBands,
    hrThresholds = context.hrThresholds,
    powerThresholds = context.powerThresholds,
    dfaA1ThresholdT1 = context.dfaA1ThresholdT1,
    dfaA1ThresholdT2 = context.dfaA1ThresholdT2,
    dataMin = dataMin,
    dataMax = dataMax,
    isDarkSurface = context.isDarkSurface,
    topAlpha = topAlpha,
    bottomAlpha = bottomAlpha,
    hasCustomColorOverride = context.hasCustomColorOverride
)

@Composable
private fun rememberTelemetryChartDrawPaints(unit: MyUnits): TelemetryChartDrawPaints {
    val colorScheme = MaterialTheme.colorScheme
    val distanceFormatter = remember(unit) { DistanceFormatter() }
    val axisTextPaint = remember(colorScheme) {
        Paint().apply {
            color = colorScheme.onSurfaceVariant.toArgb()
            textSize = AXIS_TEXT_SIZE_PX
            isAntiAlias = true
        }
    }
    val averageLabelPaint = remember(colorScheme) {
        Paint().apply {
            color = colorScheme.onSurfaceVariant.toArgb()
            textSize = AXIS_TEXT_SIZE_PX
            isAntiAlias = true
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val zoneLabelPaint = remember(colorScheme) {
        Paint().apply {
            color = colorScheme.onSurfaceVariant.toArgb()
            textSize = ZONE_LABEL_TEXT_SIZE_PX
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }
    return remember(axisTextPaint, averageLabelPaint, zoneLabelPaint, distanceFormatter) {
        TelemetryChartDrawPaints(axisTextPaint, averageLabelPaint, zoneLabelPaint, distanceFormatter)
    }
}
