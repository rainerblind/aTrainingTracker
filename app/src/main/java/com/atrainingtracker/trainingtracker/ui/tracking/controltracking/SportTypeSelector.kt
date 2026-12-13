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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private data class SportItemSpec(
    val sport: BSportType,
    val iconRes: Int,
    val fallbackVector: ImageVector,
    val labelRes: Int
)

/**
 * Sport type selection bar for Run, Bike, and Other activities.
 *
 * Renders scalable multi-color vector drawables (`R.drawable.bsport_run`, `R.drawable.bsport_bike`,
 * `R.drawable.bsport_other`) compiled directly from the Xfig 3.2 master geometry (`REQ-UI-375`) with
 * `Color.Unspecified` when selected and theme-aware `onSurfaceVariant` desaturation when unselected.
 */
@Composable
fun SportTypeSelector(
    currentSport: BSportType,
    onSportSelected: (BSportType) -> Unit,
    modifier: Modifier = Modifier,
    isUserSportLocked: Boolean = false
) {
    // Parity with your current implementation's drawables, strings, and defensive fallback vectors
    val sports = listOf(
        SportItemSpec(BSportType.RUN, R.drawable.bsport_run, Icons.AutoMirrored.Filled.DirectionsRun, R.string.sport_type_run),
        SportItemSpec(BSportType.BIKE, R.drawable.bsport_bike, Icons.AutoMirrored.Filled.DirectionsBike, R.string.sport_type_bike),
        SportItemSpec(BSportType.UNKNOWN, R.drawable.bsport_other, Icons.Default.FitnessCenter, R.string.sport_type_other)
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        sports.forEach { (sport, iconRes, fallbackVector, labelRes) ->
            SportItem(
                isSelected = currentSport == sport,
                isLocked = isUserSportLocked && currentSport == sport,
                iconRes = iconRes,
                fallbackVector = fallbackVector,
                labelRes = labelRes,
                onClick = { onSportSelected(sport) }
            )
        }
    }
}

@Composable
private fun SportItem(
    isSelected: Boolean,
    isLocked: Boolean,
    iconRes: Int,
    fallbackVector: ImageVector,
    labelRes: Int,
    onClick: () -> Unit
) {
    val lockedDescription = if (isLocked) stringResource(R.string.sport_type_lock_tap_to_auto_cd) else null
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .semantics { if (lockedDescription != null) stateDescription = lockedDescription }
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
        Icon(
            painter = safePainterResource(id = iconRes, fallback = fallbackVector),
            contentDescription = null,
            tint = if (isSelected) Color.Unspecified else unselectedColor,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (isLocked) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(12.dp)
                        .testTag("sport_lock_indicator")
                )
            }
            Text(
                text = stringResource(id = labelRes),
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) MaterialTheme.colorScheme.onSurface else unselectedColor
            )
        }
    }
}

// --- Previews ---

@Preview(showBackground = true, name = "Sport Selector - Bike Selected")
@Composable
private fun PreviewSportTypeSelectorBike() {
    ATrainingTrackerTheme {
        Surface {
            SportTypeSelector(
                currentSport = BSportType.BIKE,
                onSportSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Sport Selector - Run Selected")
@Composable
private fun PreviewSportTypeSelectorRun() {
    ATrainingTrackerTheme {
        Surface {
            SportTypeSelector(
                currentSport = BSportType.RUN,
                onSportSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Sport Selector - Other Selected")
@Composable
private fun PreviewSportTypeSelectorOther() {
    ATrainingTrackerTheme {
        Surface {
            SportTypeSelector(
                currentSport = BSportType.UNKNOWN,
                onSportSelected = {}
            )
        }
    }
}
