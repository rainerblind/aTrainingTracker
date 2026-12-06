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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val TELEMETRY_CARD_RADIUS_DP = 12
private const val TELEMETRY_TILE_RADIUS_DP = 8
private const val TELEMETRY_BAR_HEIGHT_DP = 6
private const val TELEMETRY_BAR_RADIUS_DP = 4
private const val TELEMETRY_PILL_BG_ALPHA = 0.14f
private const val TELEMETRY_PERCENT_DIVISOR = 100f
private const val TELEMETRY_MIN_BAR_FRACTION = 0.04f
private const val SECONDS_PER_HOUR = 3600.0
private const val METERS_PER_KM = 1000.0

private const val PREVIEW_WORKOUTS = 218
private const val PREVIEW_ANT_DEVICES = 3
private const val PREVIEW_BLE_DEVICES = 2
private const val PREVIEW_FUSED_DEVICES = 1
private const val PREVIEW_TOTAL_DEVICES = 6
private const val PREVIEW_LOGGED_SESSIONS = 196
private const val PREVIEW_AVG_SENSORS = 3.2
private const val PREVIEW_HR_COUNT = 204
private const val PREVIEW_HR_PCT = 94
private const val PREVIEW_PWR_COUNT = 142
private const val PREVIEW_PWR_PCT = 65
private const val PREVIEW_CAD_COUNT = 156
private const val PREVIEW_CAD_PCT = 72
private const val PREVIEW_BARO_COUNT = 188
private const val PREVIEW_BARO_PCT = 86
private const val PREVIEW_RADAR_COUNT = 92
private const val PREVIEW_RADAR_PCT = 42
private const val PREVIEW_MULTI_COUNT = 190
private const val PREVIEW_MULTI_PCT = 87
private const val PREVIEW_AVG_CHANNELS = 3.6
private const val PREVIEW_RADAR_VEHICLES = 1_482
private const val PREVIEW_RADAR_LARGE = 114
private const val PREVIEW_RADAR_SPEED_MPS = 26.8

/**
 * Non-gamified Technical Sensor Telemetry insight card for *My Sporting Journey*
 * (`REQ-SPT-009.1`, `ATT-10077`).
 *
 * Displays authentic offline hardware/protocol mix (`ANT+`, `BLE`, `ATT-Fused`), per-channel
 * recording coverage, multi-sensor fidelity, and optional Radar safety metrics using the
 * aTrainingTracker Blue palette. Completely omitted when [telemetry] has no backing records.
 */
@Composable
fun SportingJourneyTelemetryCard(
    telemetry: SportingSensorTelemetry,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {
    if (!telemetry.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.locales[0]
    val headerPill = resolveTelemetryHeaderPill(telemetry)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_telemetry_card"),
        shape = RoundedCornerShape(TELEMETRY_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TelemetryCardHeader(
                icon = Icons.Default.Sensors,
                iconTint = palette.accent,
                title = stringResource(R.string.sporting_journey_telemetry_title),
                pillLabel = headerPill,
                pillColor = palette.accent
            )
            if (telemetry.protocolBreakdown.hasContent) {
                ProtocolMixBlock(
                    breakdown = telemetry.protocolBreakdown,
                    palette = palette,
                    locale = locale
                )
            }
            if (telemetry.channelCoverage.isNotEmpty()) {
                ChannelCoverageBlock(
                    telemetry = telemetry,
                    palette = palette,
                    locale = locale
                )
            }
            telemetry.radarTelemetry?.takeIf { it.hasContent }?.let { radar ->
                RadarTelemetryTile(
                    radar = radar,
                    isImperial = isImperial,
                    locale = locale,
                    palette = palette
                )
            }
        }
    }
}

/**
 * Responsive non-wrapping card header that places [pillLabel] beside [title] on standard widths
 * and wraps [pillLabel] cleanly onto a second row at 130% font scale so long compound titles
 * (e.g., German `"Sensortelemetrie"` or Polish `"Telemetria czujników"`) never split mid-word.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TelemetryCardHeader(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    pillLabel: String?,
    pillColor: Color
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    hyphens = Hyphens.Auto,
                    lineBreak = LineBreak.Heading
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (!pillLabel.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(TELEMETRY_TILE_RADIUS_DP.dp),
                color = pillColor.copy(alpha = TELEMETRY_PILL_BG_ALPHA)
            ) {
                Text(
                    text = pillLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = pillColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun resolveTelemetryHeaderPill(telemetry: SportingSensorTelemetry): String? = when {
    telemetry.multiSensorWorkoutsCount > 0 -> stringResource(
        R.string.sporting_journey_telemetry_multisensor_pill,
        telemetry.multiSensorCoveragePct
    )
    telemetry.protocolBreakdown.totalActiveDevices > 0 -> stringResource(
        R.string.sporting_journey_telemetry_sensors_pill,
        telemetry.protocolBreakdown.totalActiveDevices
    )
    else -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProtocolMixBlock(
    breakdown: SensorProtocolBreakdown,
    palette: TTColor.SportingJourneyPalette,
    locale: Locale
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_telemetry_protocols"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_telemetry_protocols_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (breakdown.antPlusDevices > 0) {
                ProtocolCountPill(
                    label = stringResource(R.string.sporting_journey_telemetry_protocol_ant, breakdown.antPlusDevices),
                    accentColor = palette.accent,
                    tag = "sporting_journey_protocol_ant"
                )
            }
            if (breakdown.bleDevices > 0) {
                ProtocolCountPill(
                    label = stringResource(R.string.sporting_journey_telemetry_protocol_ble, breakdown.bleDevices),
                    accentColor = palette.circadianAccent,
                    tag = "sporting_journey_protocol_ble"
                )
            }
            if (breakdown.attFusedDevices > 0) {
                ProtocolCountPill(
                    label = stringResource(
                        R.string.sporting_journey_telemetry_protocol_fused,
                        breakdown.attFusedDevices
                    ),
                    accentColor = palette.explorerAccent,
                    tag = "sporting_journey_protocol_fused"
                )
            }
        }
        if (breakdown.trackedDeviceSessions > 0 && breakdown.averageSensorsPerSession > 0.0) {
            val avgText = String.format(locale, "%.1f", breakdown.averageSensorsPerSession)
            Text(
                text = stringResource(
                    R.string.sporting_journey_telemetry_avg_sensors,
                    avgText,
                    breakdown.trackedDeviceSessions
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProtocolCountPill(
    label: String,
    accentColor: Color,
    tag: String
) {
    Surface(
        modifier = Modifier.testTag(tag),
        shape = RoundedCornerShape(TELEMETRY_TILE_RADIUS_DP.dp),
        color = accentColor.copy(alpha = TELEMETRY_PILL_BG_ALPHA),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.30f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = accentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ChannelCoverageBlock(
    telemetry: SportingSensorTelemetry,
    palette: TTColor.SportingJourneyPalette,
    locale: Locale
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_telemetry_coverage"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_telemetry_coverage_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        telemetry.channelCoverage.forEach { item ->
            ChannelCoverageRow(item = item, palette = palette)
        }
        if (telemetry.multiSensorWorkoutsCount > 0 && telemetry.totalWorkouts > 0) {
            val avgChannelsText = String.format(locale, "%.1f", telemetry.averageChannelsPerSession)
            Text(
                text = stringResource(
                    R.string.sporting_journey_telemetry_fidelity_summary,
                    telemetry.multiSensorWorkoutsCount,
                    telemetry.totalWorkouts,
                    avgChannelsText
                ),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum",
                    hyphens = Hyphens.Auto,
                    lineBreak = LineBreak.Paragraph
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ChannelCoverageRow(
    item: SensorChannelCoverage,
    palette: TTColor.SportingJourneyPalette
) {
    val label = stringResource(resolveChannelLabelRes(item.channel))
    val barColor = resolveChannelColor(item.channel, palette)
    val fraction = (item.coveragePct / TELEMETRY_PERCENT_DIVISOR).coerceIn(TELEMETRY_MIN_BAR_FRACTION, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_channel_${item.channel.name.lowercase(Locale.ROOT)}"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(
                    R.string.sporting_journey_telemetry_channel_meta,
                    item.coveragePct,
                    item.workoutCount
                ),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(TELEMETRY_BAR_HEIGHT_DP.dp)
                .clip(RoundedCornerShape(TELEMETRY_BAR_RADIUS_DP.dp))
                .background(palette.progressTrack)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(TELEMETRY_BAR_RADIUS_DP.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun RadarTelemetryTile(
    radar: RadarSafetyTelemetry,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    val vehicleCountText = String.format(locale, "%,d", radar.totalVehiclesTracked)
    val speedText = radar.maxApproachSpeedMps?.let { mps ->
        formatApproachSpeed(mps, isImperial = isImperial, locale = locale)
    }
    val metaText = if (speedText != null) {
        stringResource(R.string.sporting_journey_telemetry_radar_meta, radar.radarWorkoutsCount, speedText)
    } else {
        stringResource(R.string.sporting_journey_telemetry_radar_meta_count_only, radar.radarWorkoutsCount)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_telemetry_radar_tile"),
        shape = RoundedCornerShape(TELEMETRY_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Radar,
                contentDescription = null,
                tint = palette.explorerAccent,
                modifier = Modifier.size(20.dp)
            )
            RadarTelemetryTileText(
                vehicleCountText = vehicleCountText,
                metaText = metaText,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun RadarTelemetryTileText(
    vehicleCountText: String,
    metaText: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_telemetry_radar_label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.sporting_journey_telemetry_radar_vehicles, vehicleCountText),
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = metaText,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFeatureSettings = "tnum",
                hyphens = Hyphens.Auto,
                lineBreak = LineBreak.Paragraph
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun resolveChannelLabelRes(channel: SensorChannelKind): Int = when (channel) {
    SensorChannelKind.HEART_RATE -> R.string.sporting_journey_telemetry_channel_hr
    SensorChannelKind.POWER -> R.string.sporting_journey_telemetry_channel_power
    SensorChannelKind.CADENCE -> R.string.sporting_journey_telemetry_channel_cadence
    SensorChannelKind.BAROMETER -> R.string.sporting_journey_telemetry_channel_baro
    SensorChannelKind.RADAR -> R.string.sporting_journey_telemetry_channel_radar
}

private fun resolveChannelColor(
    channel: SensorChannelKind,
    palette: TTColor.SportingJourneyPalette
): Color = when (channel) {
    SensorChannelKind.HEART_RATE -> palette.biologicalAccent
    SensorChannelKind.POWER -> palette.powerAccent
    SensorChannelKind.CADENCE -> palette.accent
    SensorChannelKind.BAROMETER -> palette.circadianAccent
    SensorChannelKind.RADAR -> palette.explorerAccent
}

internal fun formatApproachSpeed(
    speedMps: Double,
    isImperial: Boolean,
    locale: Locale
): String {
    val speedValue = if (isImperial) {
        (speedMps * SECONDS_PER_HOUR) / BANALService.METER_PER_MILE
    } else {
        (speedMps * SECONDS_PER_HOUR) / METERS_PER_KM
    }
    val unit = if (isImperial) "mph" else "km/h"
    return "${String.format(locale, "%.0f", speedValue)} $unit"
}

internal fun previewSensorTelemetryData(): SportingSensorTelemetry = SportingSensorTelemetry(
    totalWorkouts = PREVIEW_WORKOUTS,
    protocolBreakdown = SensorProtocolBreakdown(
        antPlusDevices = PREVIEW_ANT_DEVICES,
        bleDevices = PREVIEW_BLE_DEVICES,
        attFusedDevices = PREVIEW_FUSED_DEVICES,
        totalActiveDevices = PREVIEW_TOTAL_DEVICES,
        trackedDeviceSessions = PREVIEW_LOGGED_SESSIONS,
        averageSensorsPerSession = PREVIEW_AVG_SENSORS
    ),
    channelCoverage = listOf(
        SensorChannelCoverage(SensorChannelKind.HEART_RATE, PREVIEW_HR_COUNT, PREVIEW_HR_PCT),
        SensorChannelCoverage(SensorChannelKind.BAROMETER, PREVIEW_BARO_COUNT, PREVIEW_BARO_PCT),
        SensorChannelCoverage(SensorChannelKind.CADENCE, PREVIEW_CAD_COUNT, PREVIEW_CAD_PCT),
        SensorChannelCoverage(SensorChannelKind.POWER, PREVIEW_PWR_COUNT, PREVIEW_PWR_PCT),
        SensorChannelCoverage(SensorChannelKind.RADAR, PREVIEW_RADAR_COUNT, PREVIEW_RADAR_PCT)
    ),
    multiSensorWorkoutsCount = PREVIEW_MULTI_COUNT,
    multiSensorCoveragePct = PREVIEW_MULTI_PCT,
    averageChannelsPerSession = PREVIEW_AVG_CHANNELS,
    radarTelemetry = RadarSafetyTelemetry(
        radarWorkoutsCount = PREVIEW_RADAR_COUNT,
        totalVehiclesTracked = PREVIEW_RADAR_VEHICLES,
        largeVehiclesTracked = PREVIEW_RADAR_LARGE,
        maxApproachSpeedMps = PREVIEW_RADAR_SPEED_MPS
    )
)

@Preview(name = "Sensor Telemetry Light", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyTelemetryCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        SportingJourneyTelemetryCard(
            telemetry = previewSensorTelemetryData(),
            isImperial = false,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Sensor Telemetry Dark", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyTelemetryCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        SportingJourneyTelemetryCard(
            telemetry = previewSensorTelemetryData(),
            isImperial = false,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Sensor Telemetry AMOLED Imperial", showBackground = true, widthDp = 360)
@Composable
private fun SportingJourneyTelemetryCardAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        SportingJourneyTelemetryCard(
            telemetry = previewSensorTelemetryData(),
            isImperial = true,
            modifier = Modifier.padding(16.dp)
        )
    }
}
