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

package com.atrainingtracker.trainingtracker.ui.components.workoutdescription

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val DESCRIPTION_MAX_LINES = 3

@Composable
fun WorkoutDescription(
    data: DescriptionData,
    modifier: Modifier = Modifier
) {
    // Only render the Column if at least one field is not null/blank
    val hasContent = !data.description.isNullOrBlank() ||
        !data.goal.isNullOrBlank() ||
        !data.method.isNullOrBlank()
    if (hasContent) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DescriptionRow(
                iconRes = R.drawable.ic_workout_description,
                text = data.description
            )
            DescriptionRow(
                iconRes = R.drawable.ic_workout_goal,
                text = data.goal
            )
            DescriptionRow(
                iconRes = R.drawable.ic_workout_method,
                text = data.method
            )
        }
    }
}

@Composable
private fun DescriptionRow(
    iconRes: Int,
    text: String?
) {
    if (!text.isNullOrBlank()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = safePainterResource(id = iconRes),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = DESCRIPTION_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(showBackground = true, name = "Full Content - Light")
@Composable
private fun PreviewWorkoutDescription() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            WorkoutDescription(
                data = DescriptionData(
                    description = "A short run through the forest to test the new shoes.",
                    goal = "Keep a steady pace below 6:00 min/km.",
                    method = "Fartlek with 5 intervals."
                )
            )
        }
    }
}

@Preview(showBackground = true, name = "Partial Content - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewWorkoutDescriptionPartial() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            WorkoutDescription(
                data = DescriptionData(
                    description = "Just a quick test description.",
                    method = null,
                    goal = null
                )
            )
        }
    }
}
