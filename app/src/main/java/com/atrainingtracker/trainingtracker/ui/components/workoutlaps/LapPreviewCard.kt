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

package com.atrainingtracker.trainingtracker.ui.components.workoutlaps

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter

private const val PREVIEW_CARD_CONTAINER_ALPHA = 0.5f
private const val MIN_VALID_PACE_SPEED_MPS = 0.001
private const val PREVIEW_LAP_TIME_S = 900
private const val PREVIEW_LAP_DISTANCE_M = 3000.0
private const val PREVIEW_LAP_SPEED_MPS = 3.33

/**
 * Shared compact lap summary preview card used by [CreateLapOnMapSheet] and
 * [MoveLapBoundaryOnMapSheet] to display time, distance, and speed/pace via [LocalMetricFormatter].
 */
@Composable
internal fun LapPreviewCard(
    title: String,
    lap: LapData,
    bSportType: BSportType,
    modifier: Modifier = Modifier
) {
    val formatters = LocalMetricFormatter.current
    val isRunning = bSportType == BSportType.RUN

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(
                alpha = PREVIEW_CARD_CONTAINER_ALPHA
            )
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            MetricItem(
                iconRes = R.drawable.ic_lap_timer,
                label = stringResource(R.string.lap_table_header_time),
                value = formatters.time.format(lap.timeTotalS.toLong()),
                modifier = Modifier.fillMaxWidth()
            )

            MetricItem(
                iconRes = R.drawable.ic_distance,
                label = stringResource(R.string.lap_table_header_distance),
                value = formatters.distance.format_with_units(lap.distanceTotalM),
                modifier = Modifier.fillMaxWidth()
            )

            val speedPaceFormatted = if (isRunning) {
                if (lap.speedAverageMps > MIN_VALID_PACE_SPEED_MPS) {
                    formatters.pace.format_with_units(1.0 / lap.speedAverageMps)
                } else {
                    "--"
                }
            } else {
                formatters.speed.format_with_units(lap.speedAverageMps)
            }

            MetricItem(
                iconRes = R.drawable.ic_speed,
                label = stringResource(if (isRunning) R.string.pace_short else R.string.speed_short),
                value = speedPaceFormatted,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Preview(name = "Lap Preview Card - Light", showBackground = true)
@Preview(
    name = "Lap Preview Card - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun LapPreviewCardPreview() {
    ATrainingTrackerTheme(setWindowColors = false) {
        LapPreviewCard(
            title = "Lap 1",
            lap = LapData(
                workoutId = 1L,
                lapNr = 1L,
                timeTotalS = PREVIEW_LAP_TIME_S,
                distanceTotalM = PREVIEW_LAP_DISTANCE_M,
                speedAverageMps = PREVIEW_LAP_SPEED_MPS
            ),
            bSportType = BSportType.RUN
        )
    }
}
