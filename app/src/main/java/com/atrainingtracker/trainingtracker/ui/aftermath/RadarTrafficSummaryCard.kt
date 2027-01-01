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

package com.atrainingtracker.trainingtracker.ui.aftermath

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter

/**
 * Dedicated Aftermath summary card displaying post-workout cycling rearview radar traffic statistics (REQ-RAD-005, REQ-UI-2784 / ATT-5088, ATT-8440).
 */
@Composable
fun RadarTrafficSummaryCard(
    summary: RadarTrafficSummary?,
    modifier: Modifier = Modifier
) {
    if (summary == null) return
    val locale = LocalConfiguration.current.locales[0]
    val speedFormatter = LocalMetricFormatter.current.speed
    val safeTotalVehicles = summary.totalVehicles.coerceAtLeast(0)
    val safeVehiclesPerKm = summary.vehiclesPerKm.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val safeVehiclesPerHour = summary.vehiclesPerHour.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val safeMaxApproachSpeedMps = summary.maxApproachSpeedMps.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val safeMaxVehicleSpeedMps = summary.maxVehicleSpeedMps.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val safeHighThreatPassCount = summary.highThreatPassCount.coerceAtLeast(0)
    val safeClosePassCount = summary.closePassCount.coerceAtLeast(0)
    val safeHeavyVehicleCount = summary.heavyVehicleCount.coerceAtLeast(0)
    val metricLabelStyle = MaterialTheme.typography.labelSmall.copy(
        hyphens = Hyphens.Auto,
        lineBreak = LineBreak.Simple
    )
    val densityLabelStyle = MaterialTheme.typography.labelSmall.copy(
        hyphens = Hyphens.Auto,
        lineBreak = LineBreak.Heading
    )
    val metricValueStyle = MaterialTheme.typography.bodyMedium.copy(
        fontWeight = FontWeight.Bold,
        lineBreak = LineBreak.Heading
    )

    ElevatedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row: Icon + Title
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.bike_radar),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = androidx.compose.ui.graphics.Color.Unspecified
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.radar_traffic_card_title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        hyphens = Hyphens.Auto,
                        lineBreak = LineBreak.Simple
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )

            // Row 1: Volume & Density
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RadarMetricCell(
                    label = stringResource(R.string.radar_total_vehicles),
                    value = safeTotalVehicles.toString(),
                    labelStyle = metricLabelStyle,
                    valueStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                RadarMetricCell(
                    label = stringResource(R.string.radar_traffic_density_km),
                    value = String.format(locale, "%.1f", safeVehiclesPerKm),
                    labelStyle = densityLabelStyle,
                    valueStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                RadarMetricCell(
                    label = stringResource(R.string.radar_traffic_density_hour),
                    value = String.format(locale, "%.1f", safeVehiclesPerHour),
                    labelStyle = densityLabelStyle,
                    valueStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 2: Speeds & Threat Levels
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RadarMetricCell(
                    label = stringResource(R.string.radar_max_closing_speed),
                    value = speedFormatter.format_with_units(safeMaxApproachSpeedMps),
                    valueStyle = metricValueStyle,
                    labelStyle = metricLabelStyle,
                    modifier = Modifier.weight(1f)
                )
                RadarMetricCell(
                    label = stringResource(R.string.radar_max_vehicle_speed),
                    value = speedFormatter.format_with_units(safeMaxVehicleSpeedMps),
                    valueStyle = metricValueStyle,
                    labelStyle = metricLabelStyle,
                    modifier = Modifier.weight(1f)
                )
                RadarMetricCell(
                    label = stringResource(R.string.radar_high_threat_passes),
                    value = safeHighThreatPassCount.toString(),
                    labelStyle = metricLabelStyle,
                    valueStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 3: Clearance & Vehicle Sizes (REQ-TRK-073.7 / ATT-5096)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val minClearanceStr = summary.minPassingDistanceM?.takeIf { it.isFinite() && it >= 0.0 }?.let {
                    String.format(locale, "%.1f m", it)
                } ?: "–"
                RadarMetricCell(
                    label = stringResource(R.string.radar_min_passing_distance),
                    value = minClearanceStr,
                    labelStyle = metricLabelStyle,
                    valueStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                val closePassStr = if (safeClosePassCount > 0) {
                    "⚠️ $safeClosePassCount"
                } else {
                    "0"
                }
                RadarMetricCell(
                    label = stringResource(R.string.radar_close_passes_count_label),
                    value = closePassStr,
                    labelStyle = metricLabelStyle,
                    valueStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                RadarMetricCell(
                    label = stringResource(R.string.radar_heavy_vehicle_share),
                    value = safeHeavyVehicleCount.toString(),
                    labelStyle = metricLabelStyle,
                    valueStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Multi-line label metric tile scoped to [RadarTrafficSummaryCard] so long localized radar labels
 * wrap cleanly at 360 dp / 130% font scale without modifying shared single-line [MetricItem] callers.
 */
@Composable
private fun RadarMetricCell(
    label: String,
    value: String,
    labelStyle: TextStyle,
    valueStyle: TextStyle,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = labelStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = valueStyle.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
