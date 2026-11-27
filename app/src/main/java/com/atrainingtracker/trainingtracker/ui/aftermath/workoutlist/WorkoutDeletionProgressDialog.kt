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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

internal const val WORKOUT_DELETION_DIALOG_TAG = "workout_deletion_progress_dialog"
internal const val WORKOUT_DELETION_MESSAGE_TAG = "workout_deletion_message"
internal const val WORKOUT_DELETION_COUNTER_TAG = "workout_deletion_counter"
internal const val WORKOUT_DELETION_RESYNCING_TAG = "workout_deletion_resyncing"
private const val DELETION_NAME_LINES = 2

/**
 * Non-dismissible modal progress dialog displayed during bulk workout deletion.
 *
 * Uses a fixed 2-line workout-name budget and a shared body height across [DeletionProgress.Deleting],
 * [DeletionProgress.InProgress], and [DeletionProgress.Resyncing] to prevent vertical layout jumping.
 */
@Composable
fun WorkoutDeletionProgressDialog(
    progress: DeletionProgress
) {
    if (progress == DeletionProgress.Idle) return

    Dialog(
        onDismissRequest = {}, // Non-dismissible during active deletion
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .testTag(WORKOUT_DELETION_DIALOG_TAG)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.deleteOldWorkouts),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = DELETION_NAME_LINES,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))

                WorkoutDeletionProgressBody(progress = progress)
            }
        }
    }
}

@Composable
private fun WorkoutDeletionProgressBody(
    progress: DeletionProgress
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart
    ) {
        when (progress) {
            is DeletionProgress.Deleting -> {
                DeletionLinearProgressContent(
                    workoutName = progress.workoutName,
                    progressFraction = progress.progress,
                    counterText = "${progress.current} / ${progress.total}"
                )
            }

            is DeletionProgress.InProgress -> {
                DeletionLinearProgressContent(
                    workoutName = progress.workoutName,
                    progressFraction = null,
                    counterText = null
                )
            }

            is DeletionProgress.Resyncing -> {
                // Reserve the exact measured height of the linear progress layout across all font scales.
                DeletionLinearProgressContent(
                    workoutName = "",
                    progressFraction = 0f,
                    counterText = "",
                    modifier = Modifier
                        .drawWithContent {}
                        .clearAndSetSemantics {}
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(WORKOUT_DELETION_RESYNCING_TAG)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = stringResource(R.string.please_wait),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = DELETION_NAME_LINES,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            DeletionProgress.Idle -> {
                // Handled by early return
            }
        }
    }
}

@Composable
private fun DeletionLinearProgressContent(
    workoutName: String,
    progressFraction: Float?,
    counterText: String?,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.deleting_workout, workoutName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = DELETION_NAME_LINES,
            maxLines = DELETION_NAME_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(WORKOUT_DELETION_MESSAGE_TAG)
        )

        Spacer(modifier = Modifier.height(16.dp))

        if (progressFraction != null) {
            LinearProgressIndicator(
                progress = { progressFraction },
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Text(
                text = counterText ?: "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 1,
                maxLines = 1,
                softWrap = false,
                modifier = if (counterText != null) {
                    Modifier.testTag(WORKOUT_DELETION_COUNTER_TAG)
                } else {
                    Modifier
                }
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun WorkoutDeletionProgressDialogDeletingPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        WorkoutDeletionProgressDialog(
            progress = DeletionProgress.Deleting(
                current = 42,
                total = 2839,
                workoutName = "30/07/2012 Walmendinger Horn -> Schwarzwasserhütte -> Ifen",
                workoutId = 42L
            )
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun WorkoutDeletionProgressDialogResyncingPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        WorkoutDeletionProgressDialog(
            progress = DeletionProgress.Resyncing
        )
    }
}
