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

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import java.util.Locale

private const val MAX_HR_ZONE = 5
private const val MIN_RUN_PACE_SPEED_MPS = 0.55
private const val BADGE_BORDER_ALPHA = 0.6f
private const val EMPTY_GRID_ALPHA = 0.25f
private const val EMPTY_GRID_TOP_FRACTION = 0.2f
private const val EMPTY_GRID_MID_FRACTION = 0.5f
private const val EMPTY_GRID_BOTTOM_FRACTION = 0.8f
private val HEADER_START_PADDING = 16.dp
private val HEADER_LANDSCAPE_END_PADDING = 4.dp
private val HEADER_PORTRAIT_END_PADDING = 8.dp
private val HEADER_OVERLAY_PORTRAIT_END_PADDING = 16.dp
private val BADGE_CORNER_RADIUS = 8.dp
private val BADGE_SHADOW_ELEVATION = 3.dp
private val BADGE_TONAL_ELEVATION = 2.dp
private val BADGE_OUTER_H_PADDING = 4.dp
private val BADGE_INNER_H_PADDING = 8.dp
private val BADGE_INNER_V_PADDING = 3.dp
private val BADGE_PRIMARY_ROW_SPACING = 6.dp
private val BADGE_TELEMETRY_ROW_SPACING = 8.dp
private val EMPTY_ROW_PADDING = 16.dp
private val EMPTY_ROW_SPACING = 8.dp
private val EMPTY_ICON_SIZE = 18.dp

@Composable
internal fun ElevationProfileHeader(
    headerTitle: String?,
    isLandscape: Boolean,
    hasMultiSourceOverlays: Boolean,
    showZoomControls: Boolean,
    showLegend: Boolean,
    onToggleLegend: () -> Unit,
    overlaySeries: List<TelemetrySourceSeries>,
    effectiveEnabledOverlayIds: Set<String>,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    onToggleOverlay: (String) -> Unit,
    effectiveSingleSourceName: String?,
    unit: MyUnits
) {
    val colorScheme = MaterialTheme.colorScheme
    val trailingActions: @Composable RowScope.() -> Unit = {
        if (hasMultiSourceOverlays) {
            MultiSensorOverlayLayersButton(
                metricType = TelemetryMetricType.ALTITUDE,
                overlaySeries = overlaySeries,
                enabledOverlayIds = effectiveEnabledOverlayIds,
                activeOverlaySeries = activeOverlaySeries,
                onToggleOverlay = onToggleOverlay,
                unit = unit
            )
        }
        if (showZoomControls) {
            IconButton(
                onClick = onToggleLegend,
                modifier = Modifier
                    .size(CHART_HEADER_ACTION_BUTTON_SIZE)
                    .testTag("elevation_profile_legend_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = stringResource(R.string.legend),
                    modifier = Modifier.size(CHART_HEADER_ACTION_ICON_SIZE),
                    tint = if (showLegend) colorScheme.primary else colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (headerTitle != null) {
        ElevationProfileTitledHeader(
            headerTitle = headerTitle,
            isLandscape = isLandscape,
            hasMultiSourceOverlays = hasMultiSourceOverlays,
            showZoomControls = showZoomControls,
            overlaySeries = overlaySeries,
            activeOverlaySeries = activeOverlaySeries,
            effectiveSingleSourceName = effectiveSingleSourceName,
            unit = unit,
            trailingActions = trailingActions
        )
    } else if (hasMultiSourceOverlays || showZoomControls) {
        ElevationProfileUntitledHeader(
            isLandscape = isLandscape,
            hasMultiSourceOverlays = hasMultiSourceOverlays,
            overlaySeries = overlaySeries,
            activeOverlaySeries = activeOverlaySeries,
            effectiveSingleSourceName = effectiveSingleSourceName,
            unit = unit,
            trailingActions = trailingActions
        )
    }
}

@Composable
private fun ElevationProfileTitledHeader(
    headerTitle: String,
    isLandscape: Boolean,
    hasMultiSourceOverlays: Boolean,
    showZoomControls: Boolean,
    overlaySeries: List<TelemetrySourceSeries>,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    effectiveSingleSourceName: String?,
    unit: MyUnits,
    trailingActions: @Composable RowScope.() -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    ChartHeaderRow(
        title = headerTitle,
        isLandscape = isLandscape,
        hasTrailingActions = hasMultiSourceOverlays || showZoomControls,
        rowTestTag = "elevation_profile_header_row",
        titleTestTag = "elevation_profile_header_title",
        maxTitleLines = 1,
        singleSourceAttribution = effectiveSingleSourceName?.let { source ->
            {
                SingleSourceAttributionPill(
                    metricType = TelemetryMetricType.ALTITUDE,
                    sourceName = source,
                    dotColor = primaryColor
                )
            }
        },
        trailingActions = trailingActions
    )
    if (hasMultiSourceOverlays && activeOverlaySeries.isNotEmpty()) {
        val endPad = if (isLandscape) HEADER_LANDSCAPE_END_PADDING else HEADER_OVERLAY_PORTRAIT_END_PADDING
        MultiSensorMeanLegendRow(
            metricType = TelemetryMetricType.ALTITUDE,
            overlaySeries = overlaySeries,
            activeOverlaySeries = activeOverlaySeries,
            unit = unit,
            paceCeilingMinKm = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
            isDarkSurface = false,
            avoidZoneColors = false,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = HEADER_START_PADDING, end = endPad, bottom = 2.dp)
        )
    }
}

@Composable
private fun ElevationProfileUntitledHeader(
    isLandscape: Boolean,
    hasMultiSourceOverlays: Boolean,
    overlaySeries: List<TelemetrySourceSeries>,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    effectiveSingleSourceName: String?,
    unit: MyUnits,
    trailingActions: @Composable RowScope.() -> Unit
) {
    val endPad = if (isLandscape) HEADER_LANDSCAPE_END_PADDING else HEADER_PORTRAIT_END_PADDING
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = HEADER_START_PADDING, end = endPad)
            .testTag("elevation_profile_header_row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (hasMultiSourceOverlays && activeOverlaySeries.isNotEmpty()) {
            MultiSensorMeanLegendRow(
                metricType = TelemetryMetricType.ALTITUDE,
                overlaySeries = overlaySeries,
                activeOverlaySeries = activeOverlaySeries,
                unit = unit,
                paceCeilingMinKm = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
                isDarkSurface = false,
                avoidZoneColors = false,
                modifier = Modifier.weight(1f)
            )
        } else if (effectiveSingleSourceName != null) {
            Box(modifier = Modifier.weight(1f).padding(end = HEADER_PORTRAIT_END_PADDING)) {
                SingleSourceAttributionPill(
                    metricType = TelemetryMetricType.ALTITUDE,
                    sourceName = effectiveSingleSourceName,
                    dotColor = MaterialTheme.colorScheme.primary
                )
            }
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
            content = trailingActions
        )
    }
}

/**
 * Floating telemetry badge for multi-metric post-workout profile scrubbing.
 * Displays instantaneous Distance, Time, Altitude, Slope, HR, Power, and Speed/Pace.
 * (`REQ-UI-201` / `ATT-1391`)
 */
@Composable
fun ScrubbingTelemetryBadge(
    point: PathPoint,
    bSportType: BSportType,
    altitude: Double? = null,
    unit: MyUnits,
    xAxisDomain: ProfileXAxisDomain,
    modifier: Modifier = Modifier,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    overlayReadoutText: String? = null
) {
    val context = LocalContext.current
    val currentLocale = LocalConfiguration.current.locales[0]
    val effectiveHrThresholds = remember(hrZoneThresholds, bSportType, context) {
        hrZoneThresholds ?: TelemetryZoneMath.loadHeartRateThresholds(context, bSportType)
    }
    val effectivePowerThresholds = remember(powerZoneThresholds, context) {
        powerZoneThresholds ?: TelemetryZoneMath.loadPowerThresholds(context)
    }
    val distanceFormatter = remember(unit) { DistanceFormatter() }
    val altitudeFormatter = remember(unit) { AltitudeFormatter() }
    val speedFormatter = remember(unit) { SpeedFormatter() }
    val paceFormatter = remember(unit) { PaceFormatter() }

    Surface(
        shape = RoundedCornerShape(BADGE_CORNER_RADIUS),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = TTAlpha.Overlay),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shadowElevation = BADGE_SHADOW_ELEVATION,
        tonalElevation = BADGE_TONAL_ELEVATION,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = BADGE_BORDER_ALPHA)),
        modifier = modifier
            .padding(horizontal = BADGE_OUTER_H_PADDING)
            .testTag("scrubbing_telemetry_badge")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = BADGE_INNER_H_PADDING, vertical = BADGE_INNER_V_PADDING),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            ScrubbingBadgeSpatialRow(
                point = point,
                altitude = altitude,
                xAxisDomain = xAxisDomain,
                currentLocale = currentLocale,
                distanceFormatter = distanceFormatter,
                altitudeFormatter = altitudeFormatter
            )
            ScrubbingBadgeTelemetryRow(
                point = point,
                bSportType = bSportType,
                hrThresholds = effectiveHrThresholds,
                powerThresholds = effectivePowerThresholds,
                speedFormatter = speedFormatter,
                paceFormatter = paceFormatter
            )
            if (!overlayReadoutText.isNullOrEmpty()) {
                Text(
                    text = overlayReadoutText,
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
private fun ScrubbingBadgeSpatialRow(
    point: PathPoint,
    altitude: Double?,
    xAxisDomain: ProfileXAxisDomain,
    currentLocale: Locale,
    distanceFormatter: DistanceFormatter,
    altitudeFormatter: AltitudeFormatter
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(BADGE_PRIMARY_ROW_SPACING),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val primaryText = if (xAxisDomain == ProfileXAxisDomain.TIME) {
            val distStr = if (point.distance > 0.0) {
                " • ${distanceFormatter.format_with_units(point.distance)}"
            } else {
                ""
            }
            "${ElevationProfileZoomMath.formatTimeTick(point.timeSec)}$distStr"
        } else {
            val timeStr = if (point.timeSec > 0) {
                " • ${ElevationProfileZoomMath.formatTimeTick(point.timeSec)}"
            } else {
                ""
            }
            "${distanceFormatter.format_with_units(point.distance)}$timeStr"
        }
        Text(
            text = primaryText,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "•",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val altStr = if (altitude != null) altitudeFormatter.format_with_units(altitude) else "--"
        val slopeVal = point.slope
        val slopeStr = if (slopeVal != null) {
            val sign = if (slopeVal > 0) "+" else ""
            " ($sign${String.format(currentLocale, "%.1f", slopeVal)}%)"
        } else {
            ""
        }
        Text(
            text = "$altStr$slopeStr",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ScrubbingBadgeTelemetryRow(
    point: PathPoint,
    bSportType: BSportType,
    hrThresholds: HeartRateZoneThresholds?,
    powerThresholds: PowerZoneThresholds?,
    speedFormatter: SpeedFormatter,
    paceFormatter: PaceFormatter
) {
    val hasHr = point.hr != null && point.hr > 0
    val hasPower = point.power != null && point.power >= 0
    val hasSpeed = point.speedMps != null && point.speedMps > 0.0
    if (!hasHr && !hasPower && !hasSpeed) return

    Row(
        horizontalArrangement = Arrangement.spacedBy(BADGE_TELEMETRY_ROW_SPACING),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasHr) {
            val hr = requireNotNull(point.hr)
            val hrZone = hrThresholds?.let { TelemetryZoneMath.determineHeartRateZone(hr.toDouble(), it) }
            ScrubbingZoneMetricText(valueText = "$hr bpm", zone = hrZone, maxZone = MAX_HR_ZONE)
        }
        if (hasPower) {
            val power = requireNotNull(point.power)
            val powerZone = powerThresholds?.let { TelemetryZoneMath.determinePowerZone(power.toDouble(), it) }
            ScrubbingZoneMetricText(
                valueText = "$power W",
                zone = powerZone,
                maxZone = TelemetryZoneMath.ZONE_COLORS.size
            )
        }
        if (hasSpeed) {
            val speed = requireNotNull(point.speedMps)
            val speedStr = if (bSportType == BSportType.RUN) {
                if (speed < MIN_RUN_PACE_SPEED_MPS) {
                    paceFormatter.format_with_units(null)
                } else {
                    paceFormatter.format_with_units(1.0 / speed)
                }
            } else {
                speedFormatter.format_with_units(speed)
            }
            Text(
                text = speedStr,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ScrubbingZoneMetricText(
    valueText: String,
    zone: Int?,
    maxZone: Int
) {
    val annotated = buildAnnotatedString {
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
            append(valueText)
        }
        if (zone != null && zone in 1..maxZone) {
            withStyle(
                SpanStyle(
                    color = TelemetryZoneMath.ZONE_COLORS[zone - 1],
                    fontWeight = FontWeight.Bold
                )
            ) {
                append(" • Z$zone")
            }
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold
    )
}

/**
 * ATT-3779 / REQ-UI-394: Placeholder empty state rendered when the Elevation Profile is enabled
 * on a tracking tab (`showEmptyState = true`) but fewer than 2 elevation points exist
 * (e.g., before tracking starts and no route is selected).
 *
 * Uses the canonical minimum elevation profile height (`calculateElevationProfileHeight(0.0)` = 70.dp)
 * in strict compliance with Design Guidelines Section 2.3 ("No Hardcoded Fixed Heights").
 */
@Composable
internal fun ElevationProfileEmptyState(
    fixedHeight: Dp? = null,
    fillMaxContainerHeight: Boolean = false,
    modifier: Modifier = Modifier
) {
    val targetHeight = fixedHeight ?: calculateElevationProfileHeight(0.0)
    val colorScheme = MaterialTheme.colorScheme

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (fillMaxContainerHeight) Modifier.fillMaxHeight() else Modifier.height(targetHeight)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val gridColor = colorScheme.outlineVariant.copy(alpha = EMPTY_GRID_ALPHA)
            val topY = h * EMPTY_GRID_TOP_FRACTION
            val midY = h * EMPTY_GRID_MID_FRACTION
            val bottomY = h * EMPTY_GRID_BOTTOM_FRACTION
            drawLine(gridColor, Offset(0f, topY), Offset(w, topY), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, midY), Offset(w, midY), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, bottomY), Offset(w, bottomY), strokeWidth = 1f)
        }

        Row(
            modifier = Modifier.padding(horizontal = EMPTY_ROW_PADDING),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EMPTY_ROW_SPACING)
        ) {
            Icon(
                imageVector = Icons.Default.Terrain,
                contentDescription = null,
                modifier = Modifier.size(EMPTY_ICON_SIZE),
                tint = colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.elevation_profile_empty_state),
                style = MaterialTheme.typography.labelMedium,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(name = "ElevationProfileEmptyState Light", showBackground = true)
@Composable
private fun ElevationProfileEmptyStateLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            ElevationProfileEmptyState()
        }
    }
}

@Preview(
    name = "ElevationProfileEmptyState Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun ElevationProfileEmptyStateDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface {
            ElevationProfileEmptyState()
        }
    }
}
