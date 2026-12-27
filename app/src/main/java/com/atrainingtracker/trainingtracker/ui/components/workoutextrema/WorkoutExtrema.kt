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

package com.atrainingtracker.trainingtracker.ui.components.workoutextrema

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.BadgeBox
import com.atrainingtracker.trainingtracker.ui.components.core.withBottomBaselineAlignment
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val EXTREMA_LABEL_COLUMN_WEIGHT = 4.3f
private const val EXTREMA_VALUE_COLUMN_WEIGHT = 1.9f

/**
 * Pure UI state-driven composable rendering the workout extrema values section (REQ-UI-506.3).
 *
 * Decouples rendering from fallback string resolutions and null filtering during composition.
 */
@Composable
fun WorkoutExtrema(
    uiState: ExtremaUiState,
    modifier: Modifier = Modifier
) {
    if (uiState.rows.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        // --- Table Header (Flat and Subtle) ---
        ExtremaRow(
            label = "",
            min = stringResource(R.string.min),
            avg = "Ø",
            max = stringResource(R.string.max),
            unit = "",
            isHeader = true,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )

        // --- Table Data Rows ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            uiState.rows.forEachIndexed { index, row ->
                ExtremaRow(
                    uiState = row,
                    modifier = Modifier.padding(vertical = 6.dp)
                )

                if (index < uiState.rows.size - 1) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(start = 28.dp) // Align divider with text after icon
                    )
                }
            }
        }
    }
}

/**
 * Backward-compatible domain model overload of [WorkoutExtrema] (REQ-UI-506.4).
 */
@Composable
fun WorkoutExtrema(
    data: ExtremaData,
    modifier: Modifier = Modifier
) {
    val uiState = remember(data) { ExtremaUiState.from(data) }
    WorkoutExtrema(uiState = uiState, modifier = modifier)
}

@Composable
private fun ExtremaRow(
    uiState: ExtremaRowUiState,
    modifier: Modifier = Modifier
) {
    ExtremaRow(
        label = uiState.label,
        min = uiState.min,
        avg = uiState.avg,
        max = uiState.max,
        unit = uiState.unit,
        modifier = modifier,
        iconResId = uiState.iconResId,
        boldMin = uiState.boldMin,
        boldAvg = uiState.boldAvg,
        boldMax = uiState.boldMax,
        isHeader = false
    )
}

@Composable
private fun ExtremaRow(
    label: String,
    min: String,
    avg: String,
    max: String,
    unit: String,
    modifier: Modifier = Modifier,
    iconResId: Int? = null,
    boldMin: Boolean = false,
    boldAvg: Boolean = false,
    boldMax: Boolean = false,
    isHeader: Boolean = false
) {
    val style = if (isHeader) {
        MaterialTheme.typography.labelSmall
    } else {
        MaterialTheme.typography.bodyLarge
    }

    val color = if (isHeader) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    // World-class typography: disable font padding to allow true baseline alignment
    val baseStyle = style.withBottomBaselineAlignment()

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom
    ) {
        // Column 0: Icon
        BadgeBox(contentAlignment = Alignment.BottomStart) {
            if (iconResId != null && !isHeader) {
                Icon(
                    painter = safePainterResource(id = iconResId),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Column 1: Sensor Label + Unit
        Row(
            modifier = Modifier.weight(EXTREMA_LABEL_COLUMN_WEIGHT),
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = label,
                modifier = Modifier.weight(1f, fill = false),
                style = if (isHeader) baseStyle else baseStyle.copy(fontSize = 16.sp),
                color = if (isHeader) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (unit.isNotEmpty() && !isHeader) {
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "[$unit]",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Column 2: Min
        val isMinDash = min == "-"
        Text(
            text = min,
            modifier = Modifier.weight(EXTREMA_VALUE_COLUMN_WEIGHT),
            style = if (boldMin && !isHeader && !isMinDash) baseStyle.copy(fontWeight = FontWeight.Bold) else baseStyle,
            color = if (isMinDash) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Disabled) else color,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )

        // Column 3: Average
        val isAvgDash = avg == "-"
        Text(
            text = avg,
            modifier = Modifier.weight(EXTREMA_VALUE_COLUMN_WEIGHT),
            style = if (((boldAvg && !isHeader) || (isHeader && avg == "Ø")) && !isAvgDash) baseStyle.copy(fontWeight = FontWeight.Bold) else baseStyle,
            color = if (isAvgDash) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Disabled) else color,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )

        // Column 4: Max
        val isMaxDash = max == "-"
        Text(
            text = max,
            modifier = Modifier.weight(EXTREMA_VALUE_COLUMN_WEIGHT),
            style = if (boldMax && !isHeader && !isMaxDash) baseStyle.copy(fontWeight = FontWeight.Bold) else baseStyle,
            color = if (isMaxDash) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Disabled) else color,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// --- Previews ---

@Preview(showBackground = true, name = "Core Performance Metrics (UI State)")
@Composable
private fun PreviewAllCoreSensorsUiState() {
    MaterialTheme {
        WorkoutExtrema(
            uiState = ExtremaUiState(
                workoutId = 123L,
                rows = listOf(
                    ExtremaRowUiState(label = "Power", unit = "W", min = "-", avg = "215", max = "640", iconResId = R.drawable.ic_power, boldAvg = true, boldMax = true),
                    ExtremaRowUiState(label = "Heart Rate", unit = "bpm", min = "65", avg = "142", max = "185", iconResId = R.drawable.ic_heart_rate, boldAvg = true, boldMax = true),
                    ExtremaRowUiState(label = "Speed", unit = "km/h", min = "-", avg = "24.5", max = "52.1", iconResId = R.drawable.ic_speed, boldAvg = true),
                    ExtremaRowUiState(label = "Pace", unit = "min/km", min = "4:30", avg = "5:12", max = "6:45", iconResId = R.drawable.ic_speed, boldAvg = true),
                    ExtremaRowUiState(label = "Cadence", unit = "rpm", min = "-", avg = "85", max = "112", iconResId = R.drawable.ic_cadence, boldAvg = true),
                    ExtremaRowUiState(
                        label = "GCT Bal.",
                        unit = "% L",
                        min = "46.8",
                        avg = "50.9",
                        max = "53.5",
                        iconResId = R.drawable.ic_cadence,
                        boldAvg = true
                    ),
                    ExtremaRowUiState(label = "Altitude", unit = "m", min = "150", avg = "210", max = "410", iconResId = R.drawable.ic_altitude, boldMin = true, boldMax = true),
                    ExtremaRowUiState(label = "Temp", unit = "°C", min = "18", avg = "22", max = "25", iconResId = R.drawable.ic_temp_max, boldMin = true, boldMax = true)
                )
            )
        )
    }
}

@Preview(showBackground = true, name = "Core Performance Metrics (Domain)")
@Composable
private fun PreviewAllCoreSensors() {
    MaterialTheme {
        WorkoutExtrema(
            data = ExtremaData(
                workoutId = 123L,
                dataRows = listOf(
                    ExtremaDataRow(sensorLabel = "Power", unitLabel = "W", minValue = "0", avgValue = "215", maxValue = "640", iconResId = R.drawable.ic_power, isMinRelevant = false, boldAvg = true, boldMax = true),
                    ExtremaDataRow(sensorLabel = "Heart Rate", unitLabel = "bpm", minValue = "65", avgValue = "142", maxValue = "185", iconResId = R.drawable.ic_heart_rate, boldAvg = true, boldMax = true),
                    ExtremaDataRow(sensorLabel = "Speed", unitLabel = "km/h", minValue = "0.0", avgValue = "24.5", maxValue = "52.1", iconResId = R.drawable.ic_speed, isMinRelevant = false, boldAvg = true),
                    ExtremaDataRow(sensorLabel = "Pace", unitLabel = "min/km", minValue = "4:30", avgValue = "5:12", maxValue = "6:45", iconResId = R.drawable.ic_speed, isMinRelevant = true, boldAvg = true),
                    ExtremaDataRow(sensorLabel = "Cadence", unitLabel = "rpm", minValue = "0", avgValue = "85", maxValue = "112", iconResId = R.drawable.ic_cadence, isMinRelevant = false, boldAvg = true),
                    ExtremaDataRow(sensorLabel = "Altitude", unitLabel = "m", minValue = "150", avgValue = "210", maxValue = "410", iconResId = R.drawable.ic_altitude, boldMin = true, boldMax = true),
                    ExtremaDataRow(sensorLabel = "Temp", unitLabel = "°C", minValue = "18", avgValue = "22", maxValue = "25", iconResId = R.drawable.ic_temp_max, boldMin = true, boldMax = true)
                )
            )
        )
    }
}

@Preview(showBackground = true, name = "Calculating State")
@Composable
private fun PreviewWorkoutExtremaCalculating() {
    MaterialTheme {
        WorkoutExtrema(
            data = ExtremaData(
                workoutId = 123L,
                dataRows = emptyList()
            )
        )
    }
}
