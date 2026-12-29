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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val EXTREMA_LABEL_COLUMN_WEIGHT = 4.3f
private const val EXTREMA_VALUE_COLUMN_WEIGHT = 1.9f
private const val PREVIEW_WORKOUT_ID = 123L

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
        ExtremaRow(
            label = "",
            min = stringResource(R.string.min),
            avg = "Ø",
            max = stringResource(R.string.max),
            unit = "",
            isHeader = true,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )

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
                        modifier = Modifier.padding(start = 28.dp)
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
    val style = if (isHeader) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyLarge
    val color = if (isHeader) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val baseStyle = style.withBottomBaselineAlignment()

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom
    ) {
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

        ExtremaLabelColumn(
            label = label,
            unit = unit,
            isHeader = isHeader,
            baseStyle = baseStyle,
            color = color
        )

        ExtremaValueCell(
            value = min,
            isBold = boldMin && !isHeader,
            baseStyle = baseStyle,
            color = color
        )
        ExtremaValueCell(
            value = avg,
            isBold = (boldAvg && !isHeader) || (isHeader && avg == "Ø"),
            baseStyle = baseStyle,
            color = color
        )
        ExtremaValueCell(
            value = max,
            isBold = boldMax && !isHeader,
            baseStyle = baseStyle,
            color = color
        )
    }
}

@Composable
private fun RowScope.ExtremaLabelColumn(
    label: String,
    unit: String,
    isHeader: Boolean,
    baseStyle: TextStyle,
    color: Color
) {
    Row(
        modifier = Modifier.weight(EXTREMA_LABEL_COLUMN_WEIGHT),
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f, fill = false),
            style = if (isHeader) baseStyle else baseStyle.copy(fontSize = 16.sp),
            color = color,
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
}

@Composable
private fun RowScope.ExtremaValueCell(
    value: String,
    isBold: Boolean,
    baseStyle: TextStyle,
    color: Color
) {
    val isDash = value == "-"
    Text(
        text = value,
        modifier = Modifier.weight(EXTREMA_VALUE_COLUMN_WEIGHT),
        style = if (isBold && !isDash) baseStyle.copy(fontWeight = FontWeight.Bold) else baseStyle,
        color = if (isDash) {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Disabled)
        } else {
            color
        },
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

private fun sampleExtremaUiState(): ExtremaUiState = ExtremaUiState(
    workoutId = PREVIEW_WORKOUT_ID,
    rows = listOf(
        ExtremaRowUiState(
            label = "Power",
            unit = "W",
            min = "-",
            avg = "215",
            max = "640",
            iconResId = R.drawable.ic_power,
            boldAvg = true,
            boldMax = true
        ),
        ExtremaRowUiState(
            label = "Heart Rate",
            unit = "bpm",
            min = "65",
            avg = "142",
            max = "185",
            iconResId = R.drawable.ic_heart_rate,
            boldAvg = true,
            boldMax = true
        ),
        ExtremaRowUiState(
            label = "Speed",
            unit = "km/h",
            min = "-",
            avg = "24.5",
            max = "52.1",
            iconResId = R.drawable.ic_speed,
            boldAvg = true
        ),
        ExtremaRowUiState(
            label = "Cadence",
            unit = "rpm",
            min = "-",
            avg = "85",
            max = "112",
            iconResId = R.drawable.ic_cadence,
            boldAvg = true
        ),
        ExtremaRowUiState(
            label = "Altitude",
            unit = "m",
            min = "150",
            avg = "210",
            max = "410",
            iconResId = R.drawable.ic_altitude,
            boldMin = true,
            boldMax = true
        )
    )
)

@Preview(showBackground = true, name = "Core Performance Metrics - Light")
@Composable
private fun PreviewAllCoreSensorsUiState() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            WorkoutExtrema(uiState = sampleExtremaUiState())
        }
    }
}

@Preview(
    showBackground = true,
    name = "Core Performance Metrics - Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewAllCoreSensorsDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            WorkoutExtrema(uiState = sampleExtremaUiState())
        }
    }
}

@Preview(showBackground = true, name = "Calculating State")
@Composable
private fun PreviewWorkoutExtremaCalculating() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            WorkoutExtrema(
                data = ExtremaData(
                    workoutId = PREVIEW_WORKOUT_ID,
                    dataRows = emptyList()
                )
            )
        }
    }
}

