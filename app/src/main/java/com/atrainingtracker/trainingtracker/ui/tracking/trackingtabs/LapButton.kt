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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha

@Composable
fun LapButton(
    modifier: Modifier = Modifier,
    trackingMode: TrackingMode,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val isTracking = trackingMode == TrackingMode.TRACKING
    val disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = TTAlpha.Subtle)
    val disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = TTAlpha.Disabled)

    // Use ElevatedButton to match the Material 3 style exactly
    ElevatedButton(
        onClick = onClick,
        enabled = isTracking,
        modifier = modifier
            .height(72.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.elevatedButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = disabledContainerColor,
            disabledContentColor = disabledContentColor
        ),
        elevation = ButtonDefaults.elevatedButtonElevation(
            defaultElevation = if (isTracking) 6.dp else 0.dp,
            disabledElevation = 0.dp
        ),
        contentPadding = PaddingValues(horizontal = if (compact) 14.dp else 32.dp, vertical = 0.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_lap_add),
                contentDescription = null,
                modifier = Modifier.size(if (compact) 32.dp else 48.dp),
                tint = if (isTracking) MaterialTheme.colorScheme.onPrimary else disabledContentColor
            )

            Spacer(Modifier.width(if (compact) 6.dp else 12.dp))

            Text(
                text = stringResource(id = R.string.Lap),
                style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displayLarge,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}


@Preview(showBackground = true, name = "Lap Button States")
@Composable
private fun PreviewLapButton() {
    ATrainingTrackerTheme {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. ACTIVE STATE (Tracking)
            Text("Active (Tracking Mode)", style = MaterialTheme.typography.labelSmall)
            LapButton(
                trackingMode = TrackingMode.TRACKING,
                onClick = {}
            )

            // 2. GHOSTED STATE (Stopped/Paused)
            Text("Ghosted (Stopped/Paused)", style = MaterialTheme.typography.labelSmall)
            LapButton(
                trackingMode = TrackingMode.PAUSED,
                onClick = {}
            )
        }
    }
}
