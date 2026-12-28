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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.banalservice.sensor.formater.StepLengthFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalOscillationFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalRatioFormatter
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import java.util.Locale
import kotlin.math.roundToInt

private const val OVERLAY_PALETTE_SIZE = 4
private const val OVERLAY_SCRUB_DOT_RADIUS_DP = 3
private const val SINGLE_SOURCE_BORDER_ALPHA = 0.6f

/**
 * Shared multi-sensor overlay helpers for [TelemetryMetricGraph] and [ElevationProfile]
 * (`REQ-PER-042.3`, `REQ-PER-044.3`, `REQ-UI-2798.2`). Handles chart-boundary unit conversion
 * (`SPEED` m/s -> user speed, `PACE` m/s -> user pace, `ALTITUDE` m -> m/ft), progressive-disclosure
 * `Layers` menus, `Ø` mean legends, secondary curve/dot rendering, and scrub header readouts.
 *
 * When [avoidZoneColors] is `true` (zone-colored `HEART_RATE` / `POWER` primary curves), resolves
 * zone-orthogonal theme-adapted contrast colors (`CYAN`, `THEME_DEFAULT`, `MAGENTA`, `TEAL`) so
 * secondary sensor overlays remain clearly distinguishable across all training zones.
 */
internal fun overlayStrokeColor(
    index: Int,
    isDarkSurface: Boolean = false,
    avoidZoneColors: Boolean = false
): Color {
    val slot = index % OVERLAY_PALETTE_SIZE
    return if (avoidZoneColors) {
        val token = when (slot) {
            0 -> TelemetryGraphColor.CYAN
            1 -> TelemetryGraphColor.THEME_DEFAULT
            2 -> TelemetryGraphColor.MAGENTA
            else -> TelemetryGraphColor.TEAL
        }
        if (isDarkSurface) token.darkColor else token.lightColor
    } else {
        when (slot) {
            0 -> TTColor.Zone2
            1 -> TTColor.Zone4
            2 -> TTColor.Zone5
            else -> TTColor.Zone3
        }
    }
}

/**
 * Converts a raw repository [TelemetrySourceSeries] sample value (`SPEED_mps` in m/s, `ALTITUDE`
 * in meters, `SLOPE` in %) into the active chart's Y-axis domain value.
 */
internal fun resolveOverlayValueForChart(
    rawValue: Double,
    metricType: TelemetryMetricType,
    unit: MyUnits,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM
): Double? {
    if (!rawValue.isFinite()) return null
    return when (metricType) {
        TelemetryMetricType.SPEED -> MyHelper.mps2userUnit(rawValue, unit)
        TelemetryMetricType.PACE -> TelemetryMetricUtils.convertSpeedMpsToPaceMinutes(
            speedMps = rawValue,
            unit = unit,
            paceCeilingMinKm = paceCeilingMinKm
        )
        TelemetryMetricType.VERTICAL_OSCILLATION ->
            RunningDynamicsChartMath.verticalOscillationToDisplayUnit(rawValue, unit)
        TelemetryMetricType.STEP_LENGTH ->
            RunningDynamicsChartMath.stepLengthToDisplayUnit(rawValue, unit)
        TelemetryMetricType.TEMPERATURE ->
            RunningDynamicsChartMath.temperatureToDisplayUnit(rawValue, unit)
        else -> rawValue
    }
}

internal fun DrawScope.drawMultiSensorOverlayScrubDots(
    overlaySeries: List<TelemetrySourceSeries>,
    allOverlaySeries: List<TelemetrySourceSeries>,
    targetValue: Double,
    isTimeDomain: Boolean,
    cursorX: Float,
    metricType: TelemetryMetricType,
    valueToY: (Double) -> Float,
    unit: MyUnits = MyUnits.METRIC,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    isDarkSurface: Boolean = false,
    avoidZoneColors: Boolean = false
) {
    val dotRadiusPx = OVERLAY_SCRUB_DOT_RADIUS_DP.dp.toPx()
    for (series in overlaySeries) {
        val rawSample = TelemetryMetricUtils.findNearestSourceValue(series.points, targetValue, isTimeDomain)
        val chartValue = rawSample?.let { resolveOverlayValueForChart(it, metricType, unit, paceCeilingMinKm) }
        if (chartValue != null) {
            val colorIdx = allOverlaySeries.indexOfFirst { it.columnName == series.columnName }.coerceAtLeast(0)
            val color = overlayStrokeColor(colorIdx, isDarkSurface = isDarkSurface, avoidZoneColors = avoidZoneColors)
            drawCircle(
                color = color,
                radius = dotRadiusPx,
                center = Offset(cursorX, valueToY(chartValue))
            )
        }
    }
}

/**
 * Formats an overlay scalar value (raw repository units) into a localized user-facing string
 * using [unit] and [paceCeilingMinKm].
 */
internal fun formatOverlayScalarWithUnit(
    rawValue: Double,
    metricType: TelemetryMetricType,
    unit: MyUnits,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    locale: Locale = Locale.getDefault(),
    altitudeFormatter: AltitudeFormatter? = null,
    speedFormatter: SpeedFormatter? = null,
    gctLeftLabel: String = "L",
    gctRightLabel: String = "R"
): String = if (!rawValue.isFinite()) {
    "--"
} else {
    formatFiniteOverlayScalar(
        rawValue = rawValue,
        metricType = metricType,
        unit = unit,
        paceCeilingMinKm = paceCeilingMinKm,
        locale = locale,
        altitudeFormatter = altitudeFormatter,
        speedFormatter = speedFormatter,
        gctLeftLabel = gctLeftLabel,
        gctRightLabel = gctRightLabel
    )
}

private fun formatFiniteOverlayScalar(
    rawValue: Double,
    metricType: TelemetryMetricType,
    unit: MyUnits,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    locale: Locale = Locale.getDefault(),
    altitudeFormatter: AltitudeFormatter? = null,
    speedFormatter: SpeedFormatter? = null,
    gctLeftLabel: String = "L",
    gctRightLabel: String = "R"
): String {
    val usesGlobalDefaults = locale == Locale.getDefault() &&
        runCatching { TrainingApplication.getUnit() == unit }.getOrDefault(false)
    return when (metricType) {
        TelemetryMetricType.HEART_RATE -> "${rawValue.roundToInt()} bpm"
        TelemetryMetricType.POWER -> "${rawValue.roundToInt()} W"
        TelemetryMetricType.CADENCE -> "${rawValue.roundToInt()} rpm"
        TelemetryMetricType.SPEED -> formatOverlaySpeed(rawValue, unit, locale, usesGlobalDefaults, speedFormatter)
        TelemetryMetricType.PACE -> formatOverlayPace(rawValue, unit, paceCeilingMinKm)
        TelemetryMetricType.SLOPE -> String.format(locale, "%.1f%%", rawValue)
        TelemetryMetricType.ALTITUDE ->
            formatOverlayAltitude(rawValue, unit, locale, usesGlobalDefaults, altitudeFormatter)
        TelemetryMetricType.W_PRIME_BAL -> String.format(locale, "%.1f kJ", rawValue)
        TelemetryMetricType.HRV_DFA_A1 -> String.format(locale, "%.2f", rawValue)
        TelemetryMetricType.HRV_RMSSD -> String.format(locale, "%.1f ms", rawValue)
        else -> formatOverlayExtendedScalar(rawValue, metricType, unit, locale, gctLeftLabel, gctRightLabel)
    }
}

private fun formatOverlaySpeed(
    rawValue: Double,
    unit: MyUnits,
    locale: Locale,
    usesGlobalDefaults: Boolean,
    speedFormatter: SpeedFormatter?
): String {
    val formatted = if (speedFormatter != null && usesGlobalDefaults) {
        runCatching { speedFormatter.format_with_units(rawValue) }.getOrNull()
    } else {
        null
    }
    return formatted ?: run {
        val speedUser = MyHelper.mps2userUnit(rawValue, unit)
        val suffix = if (unit == MyUnits.IMPERIAL) "mile/h" else "km/h"
        String.format(locale, "%.1f %s", speedUser, suffix)
    }
}

private fun formatOverlayPace(rawValue: Double, unit: MyUnits, paceCeilingMinKm: Float): String {
    val paceMin = TelemetryMetricUtils.convertSpeedMpsToPaceMinutes(rawValue, unit, paceCeilingMinKm)
    return paceMin?.let {
        val suffix = if (unit == MyUnits.IMPERIAL) "min/mile" else "min/km"
        "${TelemetryMetricUtils.formatPaceMinutes(it)} $suffix"
    } ?: "--"
}

private fun formatOverlayAltitude(
    rawValue: Double,
    unit: MyUnits,
    locale: Locale,
    usesGlobalDefaults: Boolean,
    altitudeFormatter: AltitudeFormatter?
): String {
    val resolved = altitudeFormatter ?: runCatching { AltitudeFormatter() }.getOrNull()
    val formatted = if (resolved != null && usesGlobalDefaults) {
        runCatching { resolved.format_with_units(rawValue) }.getOrNull()
    } else {
        null
    }
    return formatted ?: run {
        val altUser = if (unit == MyUnits.IMPERIAL) rawValue / BANALService.METER_PER_FOOT else rawValue
        val suffix = if (unit == MyUnits.IMPERIAL) "ft" else "m"
        String.format(locale, "%,.0f %s", altUser, suffix)
    }
}

private fun formatOverlayExtendedScalar(
    rawValue: Double,
    metricType: TelemetryMetricType,
    unit: MyUnits,
    locale: Locale,
    gctLeftLabel: String,
    gctRightLabel: String
): String = when (metricType) {
    TelemetryMetricType.VERTICAL_OSCILLATION ->
        VerticalOscillationFormatter().formatWithUnits(rawValue, unit, locale)
    TelemetryMetricType.GROUND_CONTACT_TIME -> "${rawValue.roundToInt()} ms"
    TelemetryMetricType.STEP_LENGTH -> StepLengthFormatter().formatWithUnits(rawValue, unit, locale)
    TelemetryMetricType.VERTICAL_RATIO -> VerticalRatioFormatter().formatWithUnits(rawValue, locale)
    TelemetryMetricType.GROUND_CONTACT_BALANCE ->
        GroundContactBalanceFormatter().format(rawValue, locale, gctLeftLabel, gctRightLabel)
    TelemetryMetricType.PEDAL_POWER_BALANCE ->
        com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
            .formatLeftRightPair(rawValue, gctLeftLabel, gctRightLabel)
    TelemetryMetricType.TEMPERATURE -> RunningDynamicsChartMath.formatTemperatureWithUnits(rawValue, unit, locale)
    else -> "--"
}

@Composable
internal fun resolveOverlaySourceLabel(sourceName: String): String = when (sourceName) {
    "GPS" -> stringResource(R.string.chart_overlay_source_gps)
    "Google Fused" -> stringResource(R.string.chart_overlay_source_google_fused)
    "ATT Fused" -> stringResource(R.string.chart_overlay_source_att_fused)
    "ATT Fused (Alt/Slope)" -> stringResource(R.string.chart_overlay_source_att_fused_alt_slope)
    else -> sourceName
}

@Composable
internal fun formatMeanForMetric(
    metricType: TelemetryMetricType,
    meanValue: Double,
    unit: MyUnits = MyUnits.METRIC,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM
): String {
    val configuration = LocalConfiguration.current
    val currentLocale = remember(configuration) {
        configuration.locales.let { if (it.isEmpty) Locale.getDefault() else it[0] }
    }
    val rounded = kotlin.math.round(meanValue).toInt()
    val gctLeftShort = stringResource(R.string.gct_balance_left_short)
    val gctRightShort = stringResource(R.string.gct_balance_right_short)
    return when (metricType) {
        TelemetryMetricType.HEART_RATE -> stringResource(R.string.chart_overlay_mean_bpm, rounded)
        TelemetryMetricType.POWER -> stringResource(R.string.chart_overlay_mean_watt, rounded)
        TelemetryMetricType.CADENCE -> stringResource(R.string.chart_overlay_mean_rpm, rounded)
        else -> {
            val valueStr = formatOverlayScalarWithUnit(
                rawValue = meanValue,
                metricType = metricType,
                unit = unit,
                paceCeilingMinKm = paceCeilingMinKm,
                locale = currentLocale,
                gctLeftLabel = gctLeftShort,
                gctRightLabel = gctRightShort
            )
            stringResource(R.string.chart_overlay_mean_value, valueStr)
        }
    }
}

internal val CHART_HEADER_ACTION_BUTTON_SIZE = 36.dp
internal val CHART_HEADER_ACTION_ICON_SIZE = 20.dp

/**
 * Ambient single-source sensor attribution map (`TelemetryMetricType -> normalized source name`)
 * provided by Aftermath workout detail hosts (`REQ-PER-044.6`, `ATT-10484`). Avoids threading
 * extra parameters through intermediate layout/stack signatures while remaining reactive.
 */
val LocalSingleSourceNames = compositionLocalOf<Map<TelemetryMetricType, String>> { emptyMap() }

/**
 * Resolves the effective single-source display label for [metricType] given ambient
 * [singleSourceNames] and any [overlaySeries], returning `null` whenever multi-source overlays
 * (`overlaySeries.size >= 2`) are active or no named source exists (`REQ-PER-044.6`, `ATT-10484`).
 */
internal fun resolveSingleSourceNameForMetric(
    metricType: TelemetryMetricType,
    singleSourceNames: Map<TelemetryMetricType, String>,
    overlaySeries: List<TelemetrySourceSeries>
): String? {
    if (overlaySeries.size >= 2) return null
    val mapped = singleSourceNames[metricType]
        ?: if (metricType == TelemetryMetricType.PACE) singleSourceNames[TelemetryMetricType.SPEED] else null
    return (mapped ?: overlaySeries.singleOrNull()?.sourceName)?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Compact, non-interactive sensor attribution pill displayed on single-source Aftermath telemetry
 * charts (`REQ-PER-044.6`, `ATT-10484`). Resolves technical source aliases via
 * [resolveOverlaySourceLabel], enforces single-line ellipsis (zero mid-word wrapping even at
 * `360.dp` `130%` font scale), and uses Material 3 surface/outline tokens across Light, Dark,
 * and AMOLED themes (`docs/design_guidelines.md` §5.3–5.4).
 */
@Composable
internal fun SingleSourceAttributionPill(
    metricType: TelemetryMetricType,
    sourceName: String,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    val resolvedLabel = resolveOverlaySourceLabel(sourceName).trim()
    if (resolvedLabel.isEmpty()) return
    val accessibilityLabel = stringResource(R.string.chart_single_source_cd, resolvedLabel)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = SINGLE_SOURCE_BORDER_ALPHA)),
        modifier = modifier
            .testTag("single_source_attribution_${metricType.name}")
            .semantics(mergeDescendants = true) {
                contentDescription = accessibilityLabel
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(dotColor, CircleShape)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = resolvedLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Standalone single-source attribution row used when a chart renders without a [ChartHeaderRow]
 * (`headerTitle == null`, `REQ-PER-044.6`, `ATT-10484`).
 */
@Composable
internal fun SingleSourceAttributionRow(
    metricType: TelemetryMetricType,
    sourceName: String,
    dotColor: Color,
    isLandscape: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 16.dp,
                end = if (isLandscape) 4.dp else 16.dp,
                top = 2.dp,
                bottom = 2.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SingleSourceAttributionPill(
            metricType = metricType,
            sourceName = sourceName,
            dotColor = dotColor
        )
    }
}

/**
 * Shared single-row header for [ElevationProfile] and [TelemetryMetricGraph] (`ATT-9714`,
 * refined by `ATT-10484`). Aligns the heading text (and optional wrapping single-source
 * attribution pill) on the left with compact trailing action icon(s) (`Layers`, `(i)`)
 * vertically centered on the same horizontal row, keeping right-edge glyph alignment at `16.dp`
 * in Portrait (`8.dp` row end padding + `8.dp` button inset around `20.dp` icon inside `36.dp` target).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChartHeaderRow(
    title: String,
    isLandscape: Boolean,
    hasTrailingActions: Boolean,
    modifier: Modifier = Modifier,
    rowTestTag: String? = null,
    titleTestTag: String? = null,
    maxTitleLines: Int = 2,
    singleSourceAttribution: (@Composable () -> Unit)? = null,
    trailingActions: @Composable RowScope.() -> Unit = {}
) {
    val rowModifier = modifier
        .fillMaxWidth()
        .padding(
            start = 16.dp,
            end = if (isLandscape) 4.dp else 8.dp,
            top = if (hasTrailingActions) 0.dp else 4.dp,
            bottom = if (singleSourceAttribution != null && !hasTrailingActions) 2.dp else 0.dp
        )
        .let { if (rowTestTag != null) it.testTag(rowTestTag) else it }
    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (singleSourceAttribution != null) {
            FlowRow(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = maxTitleLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.let { if (titleTestTag != null) it.testTag(titleTestTag) else it }
                )
                singleSourceAttribution()
            }
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = maxTitleLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .let { if (titleTestTag != null) it.testTag(titleTestTag) else it }
            )
        }
        if (hasTrailingActions) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
                content = trailingActions
            )
        }
    }
}

@Composable
internal fun MultiSensorOverlayLayersButton(
    metricType: TelemetryMetricType,
    overlaySeries: List<TelemetrySourceSeries>,
    enabledOverlayIds: Set<String>,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    onToggleOverlay: (String) -> Unit,
    unit: MyUnits = MyUnits.METRIC,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    isDarkSurface: Boolean = false,
    avoidZoneColors: Boolean = false
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier
                .size(CHART_HEADER_ACTION_BUTTON_SIZE)
                .testTag("multi_source_layers_button_${metricType.name}")
        ) {
            Icon(
                imageVector = Icons.Default.Layers,
                contentDescription = stringResource(R.string.chart_overlay_layers_cd),
                tint = if (activeOverlaySeries.isNotEmpty()) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(CHART_HEADER_ACTION_ICON_SIZE)
            )
        }
        MultiSensorOverlayDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            metricType = metricType,
            overlaySeries = overlaySeries,
            enabledOverlayIds = enabledOverlayIds,
            onToggleOverlay = onToggleOverlay,
            unit = unit,
            paceCeilingMinKm = paceCeilingMinKm,
            isDarkSurface = isDarkSurface,
            avoidZoneColors = avoidZoneColors
        )
    }
}

@Composable
internal fun MultiSensorOverlayControls(
    metricType: TelemetryMetricType,
    overlaySeries: List<TelemetrySourceSeries>,
    enabledOverlayIds: Set<String>,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    onToggleOverlay: (String) -> Unit,
    isLandscape: Boolean,
    unit: MyUnits = MyUnits.METRIC,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    isDarkSurface: Boolean = false,
    avoidZoneColors: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = if (isLandscape) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (activeOverlaySeries.isNotEmpty()) {
            MultiSensorMeanLegendRow(
                metricType = metricType,
                overlaySeries = overlaySeries,
                activeOverlaySeries = activeOverlaySeries,
                unit = unit,
                paceCeilingMinKm = paceCeilingMinKm,
                isDarkSurface = isDarkSurface,
                avoidZoneColors = avoidZoneColors,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }

        MultiSensorOverlayLayersButton(
            metricType = metricType,
            overlaySeries = overlaySeries,
            enabledOverlayIds = enabledOverlayIds,
            activeOverlaySeries = activeOverlaySeries,
            onToggleOverlay = onToggleOverlay,
            unit = unit,
            paceCeilingMinKm = paceCeilingMinKm,
            isDarkSurface = isDarkSurface,
            avoidZoneColors = avoidZoneColors
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MultiSensorMeanLegendRow(
    metricType: TelemetryMetricType,
    overlaySeries: List<TelemetrySourceSeries>,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    unit: MyUnits,
    paceCeilingMinKm: Float,
    isDarkSurface: Boolean,
    avoidZoneColors: Boolean,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.testTag("multi_source_mean_legend_${metricType.name}"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (series in activeOverlaySeries) {
            val colorIdx = overlaySeries.indexOfFirst { it.columnName == series.columnName }.coerceAtLeast(0)
            val label = resolveOverlaySourceLabel(series.sourceName)
            val dotColor = overlayStrokeColor(
                index = colorIdx,
                isDarkSurface = isDarkSurface,
                avoidZoneColors = avoidZoneColors
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$label: ${formatMeanForMetric(metricType, series.meanValue, unit, paceCeilingMinKm)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MultiSensorOverlayDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    metricType: TelemetryMetricType,
    overlaySeries: List<TelemetrySourceSeries>,
    enabledOverlayIds: Set<String>,
    onToggleOverlay: (String) -> Unit,
    unit: MyUnits,
    paceCeilingMinKm: Float,
    isDarkSurface: Boolean,
    avoidZoneColors: Boolean
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest
    ) {
        overlaySeries.forEachIndexed { idx, series ->
            val checked = series.columnName in enabledOverlayIds
            val meanLabel = formatMeanForMetric(metricType, series.meanValue, unit, paceCeilingMinKm)
            val label = resolveOverlaySourceLabel(series.sourceName)
            val dotColor = overlayStrokeColor(
                index = idx,
                isDarkSurface = isDarkSurface,
                avoidZoneColors = avoidZoneColors
            )
            DropdownMenuItem(
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(dotColor, CircleShape)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "$label ($meanLabel)",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                onClick = { onToggleOverlay(series.columnName) }
            )
        }
    }
}

/**
 * Resolves the lookup X-axis coordinate for overlay scrub interpolation across both GPS
 * (`DISTANCE`/`TIME`) and trackless (`TIME`) workouts (REQ-PER-042.3).
 */
internal fun resolveOverlayScrubTarget(
    pathPoints: List<PathPoint>,
    selectedDistance: Double?,
    isTimeDomain: Boolean,
    isTrackless: Boolean
): Double? = when {
    selectedDistance == null -> null
    !isTimeDomain || isTrackless -> selectedDistance
    else -> TelemetryMetricUtils.findNearestPoint(
        points = pathPoints,
        targetValue = selectedDistance,
        isTimeDomain = false
    )?.timeSec?.toDouble()
}

internal fun formatTelemetryHeaderWithOverlays(
    baseHeading: String,
    activePrimaryText: String?,
    metricType: TelemetryMetricType,
    activeOverlays: List<TelemetrySourceSeries>,
    overlayScrubTarget: Double?,
    isTimeDomain: Boolean,
    unit: MyUnits = MyUnits.METRIC,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    locale: Locale = Locale.getDefault(),
    speedFormatter: SpeedFormatter? = null,
    altitudeFormatter: AltitudeFormatter? = null,
    sourceLabelResolver: (String) -> String = { it },
    gctLeftLabel: String = "L",
    gctRightLabel: String = "R"
): String {
    if (activePrimaryText == null && (overlayScrubTarget == null || activeOverlays.isEmpty())) {
        return baseHeading
    }
    val parts = mutableListOf<String>()
    if (activePrimaryText != null) {
        parts.add("$baseHeading: $activePrimaryText")
    } else {
        parts.add(baseHeading)
    }
    if (overlayScrubTarget != null && activeOverlays.isNotEmpty()) {
        for (series in activeOverlays) {
            val rawSample = TelemetryMetricUtils.findNearestSourceValue(
                points = series.points,
                targetValue = overlayScrubTarget,
                isTimeDomain = isTimeDomain
            ) ?: continue
            val formatted = formatOverlayScalarWithUnit(
                rawValue = rawSample,
                metricType = metricType,
                unit = unit,
                paceCeilingMinKm = paceCeilingMinKm,
                locale = locale,
                altitudeFormatter = altitudeFormatter,
                speedFormatter = speedFormatter,
                gctLeftLabel = gctLeftLabel,
                gctRightLabel = gctRightLabel
            )
            parts.add("${sourceLabelResolver(series.sourceName)}: $formatted")
        }
    }
    return parts.joinToString(" • ")
}

internal fun formatPrimaryActiveValueText(
    activePoint: PathPoint?,
    metricType: TelemetryMetricType,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    unit: MyUnits = MyUnits.METRIC,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    speedFormatter: SpeedFormatter? = null,
    paceFormatter: PaceFormatter? = null,
    locale: Locale = Locale.getDefault(),
    altitudeFormatter: AltitudeFormatter? = null
): String? {
    val extracted = activePoint?.let {
        TelemetryMetricUtils.extractMetricValue(
            point = it,
            metricType = metricType,
            unit = unit,
            paceCeilingMinKm = paceCeilingMinKm
        )
    }
    return extracted?.let { value ->
        formatExtractedPrimaryValue(
            extracted = value,
            metricType = metricType,
            hrZoneThresholds = hrZoneThresholds,
            powerZoneThresholds = powerZoneThresholds,
            unit = unit,
            speedFormatter = speedFormatter,
            paceFormatter = paceFormatter,
            locale = locale,
            altitudeFormatter = altitudeFormatter
        )
    }
}

private fun formatExtractedPrimaryValue(
    extracted: Double,
    metricType: TelemetryMetricType,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    unit: MyUnits = MyUnits.METRIC,
    speedFormatter: SpeedFormatter? = null,
    paceFormatter: PaceFormatter? = null,
    locale: Locale = Locale.getDefault(),
    altitudeFormatter: AltitudeFormatter? = null
): String? = when (metricType) {
    TelemetryMetricType.HEART_RATE -> {
        val base = "${extracted.toInt()} bpm"
        val zone = hrZoneThresholds?.let {
            " • Z${TelemetryZoneMath.determineHeartRateZone(extracted, it)}"
        }.orEmpty()
        "$base$zone"
    }
    TelemetryMetricType.POWER -> {
        val base = "${extracted.toInt()} W"
        val zone = powerZoneThresholds?.let {
            " • Z${TelemetryZoneMath.determinePowerZone(extracted, it)}"
        }.orEmpty()
        "$base$zone"
    }
    TelemetryMetricType.CADENCE -> "${extracted.toInt()} rpm"
    TelemetryMetricType.SPEED -> (speedFormatter ?: SpeedFormatter()).formatUserUnitWithUnits(extracted, unit, locale)
    TelemetryMetricType.PACE -> (paceFormatter ?: PaceFormatter()).formatPaceMinutesWithUnits(extracted, unit)
    TelemetryMetricType.SLOPE -> String.format(locale, "%.1f%%", extracted)
    TelemetryMetricType.ALTITUDE -> formatOverlayScalarWithUnit(
        rawValue = extracted,
        metricType = TelemetryMetricType.ALTITUDE,
        unit = unit,
        locale = locale,
        altitudeFormatter = altitudeFormatter
    )
    else -> null
}

@Preview(name = "Single-Source Header Light", showBackground = true, widthDp = 360)
@Composable
private fun SingleSourceAttributionHeaderLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                ChartHeaderRow(
                    title = "Ground Contact Balance (%)",
                    isLandscape = false,
                    hasTrailingActions = false,
                    singleSourceAttribution = {
                        SingleSourceAttributionPill(
                            metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
                            sourceName = "Polar H10",
                            dotColor = MaterialTheme.colorScheme.primary
                        )
                    }
                )
                ChartHeaderRow(
                    title = "Step Length (m)",
                    isLandscape = false,
                    hasTrailingActions = false,
                    singleSourceAttribution = {
                        SingleSourceAttributionPill(
                            metricType = TelemetryMetricType.STEP_LENGTH,
                            sourceName = "ATT Fused",
                            dotColor = TTColor.Zone2
                        )
                    }
                )
            }
        }
    }
}

@Preview(name = "Single-Source Header Dark/AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun SingleSourceAttributionHeaderDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                ChartHeaderRow(
                    title = "Bodenkontakt-Balance (%)",
                    isLandscape = false,
                    hasTrailingActions = false,
                    singleSourceAttribution = {
                        SingleSourceAttributionPill(
                            metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
                            sourceName = "Polar H10",
                            dotColor = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
        }
    }
}
