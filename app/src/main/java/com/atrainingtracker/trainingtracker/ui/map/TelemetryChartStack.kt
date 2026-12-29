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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.banalservice.sensor.formater.StepLengthFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalOscillationFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalRatioFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Computes all [TelemetryChartKind]s that have recorded data in [path], preserving canonical
 * vertical ordering inside Workout Details `CHARTS` (`REQ-UI-214`, `REQ-PER-044.3`, `REQ-PER-044.4`,
 * `ATT-9355`, `REQ-REV-025`, `ATT-9969`):
 * mechanical/kinematic (`SPEED_PACE`, `SLOPE`, `CADENCE`, `POWER`),
 * cardiovascular/physiological (`HEART_RATE`, `W_PRIME_BAL`, `HRV_DFA_A1`, `HRV_RMSSD`),
 * and Running Dynamics (`VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`).
 */
private val TELEMETRY_CHART_KIND_PREDICATES:
    List<Pair<TelemetryChartKind, (List<PathPoint>, Boolean) -> Boolean>> = listOf(
    TelemetryChartKind.SPEED_PACE to { path, _ -> TelemetryMetricUtils.hasSpeedData(path) },
    TelemetryChartKind.SLOPE to { path, _ -> TelemetryMetricUtils.hasSlopeData(path) },
    TelemetryChartKind.CADENCE to { path, _ -> TelemetryMetricUtils.hasCadenceData(path) },
    TelemetryChartKind.POWER to { path, _ -> TelemetryMetricUtils.hasPowerData(path) },
    TelemetryChartKind.PEDAL_POWER_BALANCE to { path, _ ->
        TelemetryMetricUtils.hasPedalPowerBalanceData(path)
    },
    TelemetryChartKind.HEART_RATE to { path, _ -> TelemetryMetricUtils.hasHeartRateData(path) },
    TelemetryChartKind.W_PRIME_BAL to { path, cpEnabled ->
        cpEnabled && TelemetryMetricUtils.hasWPrimeBalData(path)
    },
    TelemetryChartKind.HRV_DFA_A1 to { path, _ -> TelemetryMetricUtils.hasHrvDfaA1Data(path) },
    TelemetryChartKind.HRV_RMSSD to { path, _ -> TelemetryMetricUtils.hasHrvRmssdData(path) },
    TelemetryChartKind.VERTICAL_OSCILLATION to { path, _ ->
        TelemetryMetricUtils.hasVerticalOscillationData(path)
    },
    TelemetryChartKind.GROUND_CONTACT_TIME to { path, _ ->
        TelemetryMetricUtils.hasGroundContactTimeData(path)
    },
    TelemetryChartKind.STEP_LENGTH to { path, _ -> TelemetryMetricUtils.hasStepLengthData(path) },
    TelemetryChartKind.VERTICAL_RATIO to { path, _ -> TelemetryMetricUtils.hasVerticalRatioData(path) },
    TelemetryChartKind.GROUND_CONTACT_BALANCE to { path, _ ->
        TelemetryMetricUtils.hasGroundContactBalanceData(path)
    },
    TelemetryChartKind.TEMPERATURE to { path, _ -> TelemetryMetricUtils.hasTemperatureData(path) }
)

/**
 * Returns whether [TelemetryChartKind] is enabled for UI display under [tuningConfig]
 * (`REQ-SET-152.3`, `ATT-10486`).
 */
fun TelemetryChartKind.isEnabledIn(tuningConfig: TuningConfig): Boolean = when (this) {
    TelemetryChartKind.STEP_LENGTH -> tuningConfig.showStepLength
    TelemetryChartKind.VERTICAL_OSCILLATION -> tuningConfig.showVerticalOscillation
    TelemetryChartKind.GROUND_CONTACT_TIME -> tuningConfig.showGroundContactTime
    TelemetryChartKind.VERTICAL_RATIO -> tuningConfig.showVerticalRatio
    TelemetryChartKind.GROUND_CONTACT_BALANCE -> tuningConfig.showGroundContactBalance
    TelemetryChartKind.W_PRIME_BAL -> tuningConfig.enableCriticalPowerModel
    else -> true
}

fun availableTelemetryChartKinds(
    path: List<PathPoint>?,
    enableCriticalPowerModel: Boolean
): List<TelemetryChartKind> {
    if (path.isNullOrEmpty()) return emptyList()
    return TELEMETRY_CHART_KIND_PREDICATES.mapNotNull { (kind, predicate) ->
        kind.takeIf { predicate(path, enableCriticalPowerModel) }
    }
}

/**
 * Computes available [TelemetryChartKind]s filtered by [tuningConfig] display visibility
 * (`REQ-SET-152.3`, `ATT-10486`).
 */
fun availableTelemetryChartKinds(
    path: List<PathPoint>?,
    tuningConfig: TuningConfig
): List<TelemetryChartKind> = availableTelemetryChartKinds(
    path = path,
    enableCriticalPowerModel = tuningConfig.enableCriticalPowerModel
).filter { it.isEnabledIn(tuningConfig) }

/**
 * Canonical availability check unifying [TrackOnMapScreen] `CHARTS` tab presence and
 * [MapDetailLayout] zoom/scroll gating (`REQ-PER-044.3`, `REQ-PER-044.4`).
 */
fun hasAnyTelemetryChartSeries(
    path: List<PathPoint>?,
    enableCriticalPowerModel: Boolean
): Boolean = availableTelemetryChartKinds(path, enableCriticalPowerModel).isNotEmpty()

/**
 * [TuningConfig]-aware telemetry chart availability check (`REQ-SET-152.3`, `ATT-10486`).
 */
fun hasAnyTelemetryChartSeries(
    path: List<PathPoint>?,
    tuningConfig: TuningConfig
): Boolean = availableTelemetryChartKinds(path, tuningConfig).isNotEmpty()

/**
 * Shared viewport and gesture interaction bundle threaded uniformly across all chart sections
 * in [TelemetryChartStack] (`REQ-UI-2803.2`).
 */
internal data class TelemetryChartViewport(
    val path: List<PathPoint>,
    val selectedDistance: Double?,
    val onDistanceSelected: (Double?) -> Unit,
    val activeTelemetryDomain: ProfileXAxisDomain,
    val isTrackless: Boolean,
    val isEffectiveTimeDomain: Boolean,
    val bSportType: BSportType,
    val zoomScale: Float,
    val startDist: Double,
    val isPanMode: Boolean,
    val onZoomChanged: (Float, Double) -> Unit,
    val enableGestures: Boolean,
    val chartModifier: Modifier,
    val showHeader: Boolean
)

/**
 * Shared vertical stack of telemetry charts (`Speed/Pace`, `Slope`, `Cadence`, `Power`, `HR`,
 * `W'bal`, `DFA a1`, `rMSSD`) with a persisted Material 3 per-chart visibility menu (`REQ-PER-044.4`, `ATT-9355`)
 * and `Rule 64` plot-alignment preservation. Used by both [MapDetailLayout] and [TrackOnMapScreen].
 */
@Composable
fun TelemetryChartStack(
    path: List<PathPoint>,
    bSportType: BSportType,
    tuningConfig: TuningConfig,
    selectedDistance: Double?,
    onDistanceSelected: (Double?) -> Unit,
    activeTelemetryDomain: ProfileXAxisDomain,
    isTrackless: Boolean,
    zoomScale: Float,
    startDist: Double,
    isPanMode: Boolean,
    onZoomChanged: (Float, Double) -> Unit,
    chartModifier: Modifier,
    modifier: Modifier = Modifier,
    enableGestures: Boolean = true,
    showVisibilitySelector: Boolean = true,
    hiddenCharts: Set<TelemetryChartKind> = emptySet(),
    onToggleChartVisibility: ((TelemetryChartKind) -> Unit)? = null,
    chartOrder: List<TelemetryChartKind> = DEFAULT_TELEMETRY_CHART_ORDER,
    onChartOrderChange: ((List<TelemetryChartKind>) -> Unit)? = null,
    onResetChartOrder: (() -> Unit)? = null,
    hrThresholds: HeartRateZoneThresholds? = null,
    powerThresholds: PowerZoneThresholds? = null,
    hrZoneDistribution: ZoneDistributionData? = null,
    powerZoneDistribution: ZoneDistributionData? = null,
    hrZoneDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS,
    powerZoneDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS,
    cardioPowerDynamics: CardioPowerDynamicsRecord? = null,
    multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>> = emptyMap(),
    showChartHeader: Boolean = true
) {
    val availableKinds = remember(path, tuningConfig) {
        availableTelemetryChartKinds(path, tuningConfig)
    }
    if (availableKinds.isEmpty()) return

    var localHiddenCharts by rememberSaveable(hiddenCharts) { mutableStateOf(hiddenCharts) }
    val effectiveHiddenCharts = if (onToggleChartVisibility != null) hiddenCharts else localHiddenCharts
    val handleToggleChart: (TelemetryChartKind) -> Unit = onToggleChartVisibility ?: { kind ->
        localHiddenCharts = if (kind in localHiddenCharts) localHiddenCharts - kind else localHiddenCharts + kind
    }

    var localChartOrder by remember(chartOrder) { mutableStateOf(normalizeTelemetryChartOrder(chartOrder)) }
    val effectiveChartOrder = if (onChartOrderChange != null) normalizeTelemetryChartOrder(chartOrder) else localChartOrder
    val handleChartOrderChange: (List<TelemetryChartKind>) -> Unit = { updated ->
        val normalized = normalizeTelemetryChartOrder(updated)
        localChartOrder = normalized
        onChartOrderChange?.invoke(normalized)
    }
    val handleResetChartOrder: () -> Unit = {
        localChartOrder = DEFAULT_TELEMETRY_CHART_ORDER
        if (onResetChartOrder != null) {
            onResetChartOrder()
        } else {
            onChartOrderChange?.invoke(DEFAULT_TELEMETRY_CHART_ORDER)
        }
    }

    val isRunning = bSportType == BSportType.RUN
    val unit = remember {
        try {
            TrainingApplication.getUnit()
        } catch (_: Throwable) {
            MyUnits.METRIC
        }
    }
    val speedFormatter = remember(unit) { SpeedFormatter() }
    val paceFormatter = remember(unit) { PaceFormatter() }
    val voFormatter = remember { VerticalOscillationFormatter() }
    val stepLengthFormatter = remember { StepLengthFormatter() }
    val verticalRatioFormatter = remember { VerticalRatioFormatter() }
    val gctBalanceFormatter = remember { GroundContactBalanceFormatter() }
    val voUnitLabel = stringResource(if (unit == MyUnits.IMPERIAL) R.string.units_inch else R.string.units_cm)
    val msUnitLabel = stringResource(R.string.units_time_ms)
    val stepLengthUnitLabel = stringResource(
        if (unit == MyUnits.IMPERIAL) R.string.units_altitude_short_imperial else R.string.units_altitude_short_metric
    )
    val percentUnitLabel = stringResource(R.string.units_percent)
    val tempUnitLabel = stringResource(
        if (unit == MyUnits.IMPERIAL) R.string.units_temperature_fahrenheit else R.string.units_temperature
    )
    val gctLeftShort = stringResource(R.string.gct_balance_left_short)
    val gctRightShort = stringResource(R.string.gct_balance_right_short)
    val pedalLeftShort = stringResource(R.string.pedal_balance_left_marker)
    val pedalRightShort = stringResource(R.string.pedal_balance_right_marker)
    val hasPowerChannelForBalance = remember(path) { path.any { it.power != null } }
    val configuration = LocalConfiguration.current
    val currentLocale = remember(configuration) {
        configuration.locales.let { if (it.isEmpty) Locale.getDefault() else it[0] }
    }
    val orderedAvailableKinds = remember(availableKinds, effectiveChartOrder) {
        orderAvailableTelemetryChartKinds(availableKinds, effectiveChartOrder)
    }
    val visibleKinds = remember(orderedAvailableKinds, effectiveHiddenCharts) {
        orderedAvailableKinds.filter { it !in effectiveHiddenCharts }
    }
    val effectiveTimeDomain = remember(activeTelemetryDomain, path) {
        ProfileDomainMath.isEffectiveTimeDomain(activeTelemetryDomain, path)
    }
    val resolvedDomain = if (effectiveTimeDomain) ProfileXAxisDomain.TIME else ProfileXAxisDomain.DISTANCE
    val viewport = TelemetryChartViewport(
        path = path,
        selectedDistance = selectedDistance,
        onDistanceSelected = onDistanceSelected,
        activeTelemetryDomain = resolvedDomain,
        isTrackless = isTrackless,
        isEffectiveTimeDomain = effectiveTimeDomain,
        bSportType = bSportType,
        zoomScale = zoomScale,
        startDist = startDist,
        isPanMode = isPanMode,
        onZoomChanged = onZoomChanged,
        enableGestures = enableGestures,
        chartModifier = chartModifier,
        showHeader = showChartHeader
    )

    Column(modifier = modifier.fillMaxWidth()) {
        if (showVisibilitySelector) {
            ChartVisibilityHeaderBar(
                availableKinds = orderedAvailableKinds,
                chartOrder = effectiveChartOrder,
                hiddenCharts = effectiveHiddenCharts,
                isRunning = isRunning,
                onToggleChartVisibility = handleToggleChart,
                onChartOrderChange = handleChartOrderChange,
                onResetChartOrder = handleResetChartOrder
            )
        }

        if (visibleKinds.isEmpty()) {
            Text(
                text = stringResource(R.string.charts_visibility_none_selected_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("charts_visibility_empty_hint")
            )
            return@Column
        }

        visibleKinds.forEachIndexed { index, kind ->
            key(kind) {
                val showTopSpacer = index > 0
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("telemetry_chart_section_${kind.name}")
                ) {
                    when (kind) {
                        TelemetryChartKind.SPEED_PACE -> OverlayTelemetryChartSection(
                            viewport = viewport,
                            metricType = if (isRunning) TelemetryMetricType.PACE else TelemetryMetricType.SPEED,
                            headingRes = if (isRunning) R.string.graph_heading_pace else R.string.graph_heading_speed,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.SPEED].orEmpty(),
                            showTopSpacer = showTopSpacer,
                            paceCeilingMinKm = tuningConfig.paceCeilingMinKm,
                            unit = unit,
                            speedFormatter = speedFormatter,
                            paceFormatter = paceFormatter
                        )
                        TelemetryChartKind.SLOPE -> OverlayTelemetryChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.SLOPE,
                            headingRes = R.string.graph_heading_slope,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.SLOPE].orEmpty(),
                            showTopSpacer = showTopSpacer,
                            paceCeilingMinKm = tuningConfig.paceCeilingMinKm,
                            unit = unit
                        )
                        TelemetryChartKind.CADENCE -> OverlayTelemetryChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.CADENCE,
                            headingRes = R.string.graph_heading_cadence,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.CADENCE].orEmpty(),
                            showTopSpacer = showTopSpacer,
                            unit = unit
                        )
                        TelemetryChartKind.POWER -> OverlayTelemetryChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.POWER,
                            headingRes = R.string.graph_heading_power,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.POWER].orEmpty(),
                            showTopSpacer = showTopSpacer,
                            powerZoneThresholds = powerThresholds,
                            zoneDistribution = powerZoneDistribution,
                            zoneDisplayMode = powerZoneDisplayMode,
                            unit = unit
                        )
                        TelemetryChartKind.HEART_RATE -> OverlayTelemetryChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.HEART_RATE,
                            headingRes = R.string.graph_heading_heart_rate,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.HEART_RATE].orEmpty(),
                            showTopSpacer = showTopSpacer,
                            hrZoneThresholds = hrThresholds,
                            zoneDistribution = hrZoneDistribution,
                            zoneDisplayMode = hrZoneDisplayMode,
                            cardioPowerDynamics = cardioPowerDynamics,
                            enableCardioPowerDynamics = tuningConfig.enableCardioPowerDynamics,
                            unit = unit
                        )
                        TelemetryChartKind.W_PRIME_BAL -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.W_PRIME_BAL,
                            heading = stringResource(R.string.w_prime_bal),
                            showTopSpacer = showTopSpacer,
                            valueFormatter = { pt -> pt.wPrimeBalKj?.let { String.format(currentLocale, "%.1f kJ", it) } }
                        )
                        TelemetryChartKind.HRV_DFA_A1 -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.HRV_DFA_A1,
                            heading = stringResource(R.string.hrv_dfa_a1),
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.HRV_DFA_A1].orEmpty(),
                            valueFormatter = { pt -> pt.hrvDfaA1?.let { String.format(currentLocale, "%.2f", it) } },
                            dfaA1ThresholdT1 = tuningConfig.dfaA1ThresholdT1,
                            dfaA1ThresholdT2 = tuningConfig.dfaA1ThresholdT2
                        )
                        TelemetryChartKind.HRV_RMSSD -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.HRV_RMSSD,
                            heading = stringResource(R.string.hrv_rmssd),
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.HRV_RMSSD].orEmpty(),
                            valueFormatter = { pt -> pt.hrvRmssd?.let { String.format(currentLocale, "%.1f ms", it) } }
                        )
                        TelemetryChartKind.VERTICAL_OSCILLATION -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.VERTICAL_OSCILLATION,
                            heading = stringResource(R.string.vertical_oscillation),
                            idleUnitSuffix = voUnitLabel,
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.VERTICAL_OSCILLATION].orEmpty(),
                            valueFormatter = { pt ->
                                pt.verticalOscillationCm
                                    ?.takeIf { it.isFinite() && it > 0.0 }
                                    ?.let { voFormatter.formatWithUnits(it, unit, currentLocale) }
                            }
                        )
                        TelemetryChartKind.GROUND_CONTACT_TIME -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.GROUND_CONTACT_TIME,
                            heading = stringResource(R.string.ground_contact_time),
                            idleUnitSuffix = msUnitLabel,
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.GROUND_CONTACT_TIME].orEmpty(),
                            valueFormatter = { pt ->
                                pt.groundContactTimeMs
                                    ?.takeIf { it.isFinite() && it > 0.0 }
                                    ?.let { "${it.roundToInt()} $msUnitLabel" }
                            }
                        )
                        TelemetryChartKind.STEP_LENGTH -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.STEP_LENGTH,
                            heading = stringResource(R.string.step_length),
                            idleUnitSuffix = stepLengthUnitLabel,
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.STEP_LENGTH].orEmpty(),
                            valueFormatter = { pt ->
                                pt.stepLengthM
                                    ?.takeIf { it.isFinite() && it > 0.0 }
                                    ?.let { stepLengthFormatter.formatWithUnits(it, unit, currentLocale) }
                            }
                        )
                        TelemetryChartKind.VERTICAL_RATIO -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.VERTICAL_RATIO,
                            heading = stringResource(R.string.vertical_ratio),
                            idleUnitSuffix = percentUnitLabel,
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.VERTICAL_RATIO].orEmpty(),
                            valueFormatter = { pt ->
                                pt.verticalRatioPct
                                    ?.takeIf { it.isFinite() && it > 0.0 }
                                    ?.let { verticalRatioFormatter.formatWithUnits(it, currentLocale) }
                            }
                        )
                        TelemetryChartKind.GROUND_CONTACT_BALANCE -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
                            heading = stringResource(R.string.ground_contact_balance),
                            idleUnitSuffix = percentUnitLabel,
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.GROUND_CONTACT_BALANCE].orEmpty(),
                            valueFormatter = { pt ->
                                pt.groundContactBalancePct
                                    ?.takeIf {
                                        it.isFinite() && it > 0.0 &&
                                            it <= RunningDynamicsChartMath.GCT_BALANCE_MAX_PCT
                                    }
                                    ?.let {
                                        gctBalanceFormatter.format(it, currentLocale, gctLeftShort, gctRightShort)
                                    }
                            }
                        )
                        TelemetryChartKind.PEDAL_POWER_BALANCE -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.PEDAL_POWER_BALANCE,
                            heading = stringResource(R.string.graph_heading_pedal_power_balance),
                            idleUnitSuffix = percentUnitLabel,
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.PEDAL_POWER_BALANCE].orEmpty(),
                            valueFormatter = { pt ->
                                pt.pedalPowerBalancePct
                                    ?.takeIf {
                                        PedalPowerBalanceMath.isValidActiveBalanceSample(
                                            balancePct = it,
                                            powerWatts = pt.power?.toDouble(),
                                            hasPowerChannel = hasPowerChannelForBalance
                                        )
                                    }
                                    ?.let {
                                        PedalPowerBalanceMath.formatLeftRightPair(it, pedalLeftShort, pedalRightShort)
                                    }
                            }
                        )
                        TelemetryChartKind.TEMPERATURE -> StandardScalarChartSection(
                            viewport = viewport,
                            metricType = TelemetryMetricType.TEMPERATURE,
                            heading = stringResource(R.string.graph_heading_temperature),
                            idleUnitSuffix = tempUnitLabel,
                            showTopSpacer = showTopSpacer,
                            unit = unit,
                            overlaySeries = multiSensorOverlays[TelemetryMetricType.TEMPERATURE].orEmpty(),
                            valueFormatter = { pt ->
                                pt.temperatureC
                                    ?.takeIf { it.isFinite() }
                                    ?.let {
                                        RunningDynamicsChartMath.formatTemperatureWithUnits(it, unit, currentLocale)
                                    }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartVisibilityHeaderBar(
    availableKinds: List<TelemetryChartKind>,
    chartOrder: List<TelemetryChartKind>,
    hiddenCharts: Set<TelemetryChartKind>,
    isRunning: Boolean,
    onToggleChartVisibility: (TelemetryChartKind) -> Unit,
    onChartOrderChange: (List<TelemetryChartKind>) -> Unit,
    onResetChartOrder: () -> Unit
) {
    var showConfigSheet by rememberSaveable { mutableStateOf(false) }
    val visibleCount = availableKinds.count { it !in hiddenCharts }
    val hasHidden = visibleCount < availableKinds.size
    val hasCustomOrder = !isDefaultTelemetryChartOrder(chartOrder)
    val isCustomized = hasHidden || hasCustomOrder

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            TextButton(
                onClick = { showConfigSheet = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag("charts_visibility_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = stringResource(R.string.charts_visibility_cd),
                    modifier = Modifier.size(16.dp),
                    tint = if (isCustomized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (hasHidden) {
                        stringResource(R.string.charts_visibility_summary, visibleCount, availableKinds.size)
                    } else {
                        stringResource(R.string.charts_visibility_button)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCustomized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (showConfigSheet) {
        TelemetryChartsConfigSheet(
            availableKinds = availableKinds,
            chartOrder = chartOrder,
            hiddenCharts = hiddenCharts,
            isRunning = isRunning,
            onToggleChartVisibility = onToggleChartVisibility,
            onChartOrderChange = onChartOrderChange,
            onResetOrder = onResetChartOrder,
            onDismiss = { showConfigSheet = false }
        )
    }
}

@Composable
private fun OverlayTelemetryChartSection(
    viewport: TelemetryChartViewport,
    metricType: TelemetryMetricType,
    headingRes: Int,
    overlaySeries: List<TelemetrySourceSeries>,
    showTopSpacer: Boolean = true,
    paceCeilingMinKm: Float = com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    unit: MyUnits = MyUnits.METRIC,
    speedFormatter: SpeedFormatter? = null,
    paceFormatter: PaceFormatter? = null,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    zoneDistribution: ZoneDistributionData? = null,
    zoneDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS,
    cardioPowerDynamics: CardioPowerDynamicsRecord? = null,
    enableCardioPowerDynamics: Boolean = true
) {
    if (showTopSpacer) {
        Spacer(modifier = Modifier.height(4.dp))
    }
    var enabledOverlayIds by rememberSaveable(metricType.name, overlaySeries.map { it.columnName }) {
        mutableStateOf(emptySet<String>())
    }
    val activePoint = viewport.selectedDistance?.let {
        TelemetryMetricUtils.findNearestPoint(viewport.path, it, isTimeDomain = viewport.isTrackless)
    }
    val configuration = LocalConfiguration.current
    val currentLocale = remember(configuration) {
        configuration.locales.let { if (it.isEmpty) Locale.getDefault() else it[0] }
    }
    val activePrimaryText = formatPrimaryActiveValueText(
        activePoint = activePoint,
        metricType = metricType,
        hrZoneThresholds = hrZoneThresholds,
        powerZoneThresholds = powerZoneThresholds,
        unit = unit,
        paceCeilingMinKm = paceCeilingMinKm,
        speedFormatter = speedFormatter,
        paceFormatter = paceFormatter,
        locale = currentLocale
    )
    val activeOverlays = if (overlaySeries.size >= 2) {
        overlaySeries.filter { it.columnName in enabledOverlayIds }
    } else {
        emptyList()
    }
    val gpsSource = stringResource(R.string.chart_overlay_source_gps)
    val googleFusedSource = stringResource(R.string.chart_overlay_source_google_fused)
    val attFusedSource = stringResource(R.string.chart_overlay_source_att_fused)
    val attAltSlopeSource = stringResource(R.string.chart_overlay_source_att_fused_alt_slope)
    val headerText = formatTelemetryHeaderWithOverlays(
        baseHeading = stringResource(headingRes),
        activePrimaryText = activePrimaryText,
        metricType = metricType,
        activeOverlays = activeOverlays,
        overlayScrubTarget = resolveOverlayScrubTarget(
            pathPoints = viewport.path,
            selectedDistance = viewport.selectedDistance,
            isTimeDomain = viewport.isEffectiveTimeDomain,
            isTrackless = viewport.isTrackless
        ),
        isTimeDomain = viewport.isEffectiveTimeDomain,
        unit = unit,
        paceCeilingMinKm = paceCeilingMinKm,
        locale = currentLocale,
        speedFormatter = speedFormatter,
        sourceLabelResolver = { name ->
            when (name) {
                "GPS" -> gpsSource
                "Google Fused" -> googleFusedSource
                "ATT Fused" -> attFusedSource
                "ATT Fused (Alt/Slope)" -> attAltSlopeSource
                else -> name
            }
        }
    )
    TelemetryMetricGraph(
        pathPoints = viewport.path,
        metricType = metricType,
        currentDistance = viewport.selectedDistance,
        onDistanceSelected = viewport.onDistanceSelected,
        xAxisDomain = viewport.activeTelemetryDomain,
        bSportType = viewport.bSportType,
        zoomScale = viewport.zoomScale,
        startDist = viewport.startDist,
        isPanMode = viewport.isPanMode,
        onZoomChanged = viewport.onZoomChanged,
        hrZoneThresholds = hrZoneThresholds,
        powerZoneThresholds = powerZoneThresholds,
        paceCeilingMinKm = paceCeilingMinKm,
        enableGestures = viewport.enableGestures,
        zoneDistribution = zoneDistribution,
        zoneDisplayMode = zoneDisplayMode,
        cardioPowerDynamics = cardioPowerDynamics,
        enableCardioPowerDynamics = enableCardioPowerDynamics,
        overlaySeries = overlaySeries,
        enabledOverlayIds = enabledOverlayIds,
        onToggleOverlay = { col ->
            enabledOverlayIds = if (col in enabledOverlayIds) enabledOverlayIds - col else enabledOverlayIds + col
        },
        headerTitle = if (viewport.showHeader) headerText else null,
        modifier = viewport.chartModifier
    )
}

@Composable
private fun StandardScalarChartSection(
    viewport: TelemetryChartViewport,
    metricType: TelemetryMetricType,
    heading: String,
    valueFormatter: (PathPoint) -> String?,
    idleUnitSuffix: String? = null,
    showTopSpacer: Boolean = true,
    unit: MyUnits = MyUnits.METRIC,
    overlaySeries: List<TelemetrySourceSeries> = emptyList(),
    dfaA1ThresholdT1: Float = 0.75f,
    dfaA1ThresholdT2: Float = 0.50f
) {
    if (showTopSpacer) {
        Spacer(modifier = Modifier.height(4.dp))
    }
    var enabledOverlayIds by rememberSaveable(metricType.name, overlaySeries.map { it.columnName }) {
        mutableStateOf(emptySet<String>())
    }
    val activePoint = viewport.selectedDistance?.let {
        TelemetryMetricUtils.findNearestPoint(
            points = viewport.path,
            targetValue = it,
            isTimeDomain = viewport.isTrackless
        )
    }
    val formattedVal = activePoint?.let(valueFormatter)
    val activeOverlays = if (overlaySeries.size >= 2) {
        overlaySeries.filter { it.columnName in enabledOverlayIds }
    } else {
        emptyList()
    }
    val headerText = resolveStandardScalarHeader(
        viewport = viewport,
        metricType = metricType,
        heading = heading,
        formattedVal = formattedVal,
        idleUnitSuffix = idleUnitSuffix,
        unit = unit,
        activeOverlays = activeOverlays
    )
    TelemetryMetricGraph(
        pathPoints = viewport.path,
        metricType = metricType,
        currentDistance = viewport.selectedDistance,
        onDistanceSelected = viewport.onDistanceSelected,
        xAxisDomain = viewport.activeTelemetryDomain,
        bSportType = viewport.bSportType,
        zoomScale = viewport.zoomScale,
        startDist = viewport.startDist,
        isPanMode = viewport.isPanMode,
        onZoomChanged = viewport.onZoomChanged,
        dfaA1ThresholdT1 = dfaA1ThresholdT1,
        dfaA1ThresholdT2 = dfaA1ThresholdT2,
        enableGestures = viewport.enableGestures,
        overlaySeries = overlaySeries,
        enabledOverlayIds = enabledOverlayIds,
        onToggleOverlay = { col ->
            enabledOverlayIds = if (col in enabledOverlayIds) enabledOverlayIds - col else enabledOverlayIds + col
        },
        headerTitle = if (viewport.showHeader) headerText else null,
        modifier = viewport.chartModifier
    )
}

@Composable
private fun resolveStandardScalarHeader(
    viewport: TelemetryChartViewport,
    metricType: TelemetryMetricType,
    heading: String,
    formattedVal: String?,
    idleUnitSuffix: String?,
    unit: MyUnits,
    activeOverlays: List<TelemetrySourceSeries>
): String {
    val overlayScrubTarget = resolveOverlayScrubTarget(
        pathPoints = viewport.path,
        selectedDistance = viewport.selectedDistance,
        isTimeDomain = viewport.isEffectiveTimeDomain,
        isTrackless = viewport.isTrackless
    )
    if (overlayScrubTarget == null || activeOverlays.isEmpty()) {
        return when {
            formattedVal != null -> "$heading: $formattedVal"
            idleUnitSuffix != null -> "$heading ($idleUnitSuffix)"
            else -> heading
        }
    }
    val configuration = LocalConfiguration.current
    val currentLocale = remember(configuration) {
        configuration.locales.let { if (it.isEmpty) Locale.getDefault() else it[0] }
    }
    val gpsSource = stringResource(R.string.chart_overlay_source_gps)
    val googleFusedSource = stringResource(R.string.chart_overlay_source_google_fused)
    val attFusedSource = stringResource(R.string.chart_overlay_source_att_fused)
    val attAltSlopeSource = stringResource(R.string.chart_overlay_source_att_fused_alt_slope)
    val gctLeftShort = stringResource(R.string.gct_balance_left_short)
    val gctRightShort = stringResource(R.string.gct_balance_right_short)
    return formatTelemetryHeaderWithOverlays(
        baseHeading = heading,
        activePrimaryText = formattedVal,
        metricType = metricType,
        activeOverlays = activeOverlays,
        overlayScrubTarget = overlayScrubTarget,
        isTimeDomain = viewport.isEffectiveTimeDomain,
        unit = unit,
        locale = currentLocale,
        gctLeftLabel = gctLeftShort,
        gctRightLabel = gctRightShort,
        sourceLabelResolver = { name ->
            when (name) {
                "GPS" -> gpsSource
                "Google Fused" -> googleFusedSource
                "ATT Fused" -> attFusedSource
                "ATT Fused (Alt/Slope)" -> attAltSlopeSource
                else -> name
            }
        }
    )
}
