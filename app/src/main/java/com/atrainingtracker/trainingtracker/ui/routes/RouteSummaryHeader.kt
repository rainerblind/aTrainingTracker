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

package com.atrainingtracker.trainingtracker.ui.routes


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.strava.PoweredByStrava
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

@Composable
fun RouteSummaryHeader(
    summary: RouteSummary,
    onToggleSelection: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    climbs: List<Climb> = emptyList(),
    onEditClick: (() -> Unit)? = null,
    showSwitch: Boolean = true,
    switchScale: Float = 0.7f
) {
    val formatters = com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // --- TOP ROW: Sport Icon and Identity (Name + Source) ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        painter = painterResource(id = summary.bSportType.iconResId),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = Color.Unspecified // Original color
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = summary.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (summary.source == RouteSource.STRAVA) {
                            PoweredByStrava(height = 10.dp)
                        } else {
                            Text(
                                text = stringResource(
                                    R.string.routes_source_label,
                                    stringResource(summary.source.displayNameResId)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
                            )
                        }
                    }

                    if (onEditClick != null) {
                        IconButton(
                            onClick = onEditClick,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.route_edit),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                // --- SECOND ROW: Metrics ---
                // Note: End padding ensures metrics don't overlap with the decoupled Switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    MetricItem(
                        iconRes = R.drawable.ic_distance,
                        value = formatters.distance.format_with_units(summary.distance),
                        isPrimary = true
                    )

                    MetricItem(
                        iconRes = R.drawable.ic_ascent,
                        value = formatters.altitude.format_with_units(summary.elevationGain),
                        isPrimary = true
                    )

                    if (climbs.isNotEmpty()) {
                        MetricItem(
                            iconRes = R.drawable.ic_altitude,
                            value = stringResource(R.string.routes_climb_count, climbs.size),
                            isPrimary = true
                        )
                    }
                }
            }

            // --- DECOUPLED CONTROL: Visibility Switch (Bottom Right Overlay) ---
            if (showSwitch) {
                Switch(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = 0.dp) // Aligned with card padding
                        .scale(switchScale),
                    checked = summary.isSelected,
                    onCheckedChange = onToggleSelection,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TTColor.RouteSelected,
                        checkedTrackColor = TTColor.RouteSelected.copy(alpha = TTAlpha.Disabled),
                        checkedBorderColor = TTColor.RouteSelected,
                        uncheckedThumbColor = TTColor.RouteUnselected,
                        uncheckedTrackColor = TTColor.RouteUnselected.copy(alpha = TTAlpha.Disabled),
                        uncheckedBorderColor = TTColor.RouteUnselected
                    )
                )
            }
        }

        // Add the description if it is not empty
        if (summary.description.isNotEmpty()) {
            HorizontalDivider(
                modifier = Modifier.padding(top = 4.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
            Text(
                text = summary.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Cycling Route - Selected")
@Composable
private fun PreviewRouteSummaryHeaderBike() {
    ATrainingTrackerTheme {
        RouteSummaryHeader(
            summary = RouteSummary(
                id = 1,
                externalId = "B-2026-X1",
                name = "Black Forest Alpine Cross",
                description =  "Long Epic Stage 1",
                isSelected = true,
                distance = 68450.0,
                elevationGain = 1250.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX,
            ),
            onToggleSelection = {},
        )
    }
}

@Preview(showBackground = true, name = "Running Route - Unselected")
@Composable
private fun PreviewRouteSummaryHeaderRun() {
    ATrainingTrackerTheme {
        RouteSummaryHeader(
            summary = RouteSummary(
                id = 2,
                externalId = "",
                name = "Park Loop",
                description = "",
                isSelected = false,
                distance = 5200.0,
                elevationGain = 15.0,
                bSportType = BSportType.RUN,
                source = RouteSource.STRAVA
            ),
            onToggleSelection = {},
        )
    }
}
